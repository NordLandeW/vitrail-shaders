package dev.vitrail.screen;

import dev.vitrail.pack.menu.MenuOption;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenAxis;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * The same setting, walked through by dragging, for the names a pack lists in {@code sliders=}. This
 * is Iris's {@code SliderElementWidget}.
 * <p>
 * A mouse drag commits on release. Keyboard steps queue immediately so that closing the screen
 * or rebuilding its rows before the next draw still preserves the displayed value.
 * <p>
 * Two widths, both Iris's: a thin marker while the cell is not being touched, drawn inside the value
 * box by {@link OptionWidget#drawWithValue}, and a wider handle on a track of its own once it is.
 */
public final class SliderWidget extends ValueWidget {

	private static final int PREVIEW_WIDTH = 4;
	private static final int HANDLE_WIDTH = 6;

	/** The least the value box may be, since it has to hold a track and not just a word. */
	private static final int VALUE_WIDTH = 35;

	private static final int WHITE = 0xFFFFFFFF;

	/** Where a line of text sits inside a cell, and Iris's number. */
	private static final int TEXT_INSET = 7;

	private boolean dragging;
	private boolean keyboardDrag;

	public SliderWidget(MenuOption option) {
		super(option);
	}

	/**
	 * How many gaps the track holds. Never nought: a slider is only ever built for a setting with at
	 * least two values, {@link MenuOption#of} seeing to that, and Iris divides by this without the
	 * guard.
	 */
	private int steps() {
		return Math.max(1, this.option.size() - 1);
	}

	private float position() {
		return (float) this.index / steps();
	}

	@Override
	public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered) {
		measure(VALUE_WIDTH);

		if (!hovered && !isFocused()) {
			drawWithValue(graphics, false, position(), PREVIEW_WIDTH);
		} else {
			drawSlider(graphics);
		}

		// The whole name, always, and not only when it had to be cut: the value box takes most of the
		// cell here, so the name is nearly always the part that gave way. Iris's rule too.
		int tipX = this.usedKeyboard ? bounds().right() : mouseX;
		int tipY = this.usedKeyboard ? bounds().position().y() : mouseY;
		if (Minecraft.getInstance().hasShiftDown()) {
			tooltip(graphics, SET_TO_DEFAULT, tipX, tipY, hovered);
		} else if (!host().showingComment()) {
			tooltip(graphics, plainLabel(), tipX, tipY, hovered);
		}

		if (this.dragging && this.keyboardDrag && !isFocused()) {
			release();
		}

		if (this.dragging && !this.keyboardDrag) {
			if (!hovered) {
				release();
			} else {
				drag(mouseX);
			}
		}
	}

	private void drawSlider(GuiGraphicsExtractor graphics) {
		ScreenRectangle at = bounds();
		int x = at.position().x();
		int y = at.position().y();

		ScreenDraw.button(graphics, x, y, at.width(), at.height(), isFocused(), forced());
		ScreenDraw.button(graphics, x + 2, y + 2, at.width() - 4, at.height() - 4, false, true);

		int space = (at.width() - 8) - HANDLE_WIDTH;
		int handle = (x + 4) + (int) (position() * space);
		ScreenDraw.button(graphics, handle, y + 4, HANDLE_WIDTH, at.height() - 8, this.dragging,
				false);

		Font font = Minecraft.getInstance().font;
		Component value = valueText();
		graphics.text(font, value,
				at.getCenterInAxis(ScreenAxis.HORIZONTAL) - font.width(value) / 2,
				y + TEXT_INSET, WHITE);
	}

	/**
	 * Where along the track the mouse is, snapped to a value. The handle lands on the value that will
	 * be written rather than staying under the mouse, so that what is drawn and what will be written
	 * are never two different things.
	 */
	private void drag(int mouseX) {
		ScreenRectangle at = bounds();
		float across = Mth.clamp(
				(float) (mouseX - (at.position().x() + 4)) / (at.width() - 8), 0.0F, 1.0F);
		int wanted = Math.min(this.option.size() - 1, (int) (across * this.option.size()));

		if (this.index != wanted) {
			this.index = wanted;
			updateLabels();
		}
	}

	private void release() {
		this.keyboardDrag = false;
		this.dragging = false;
		queue();
		host().refresh();
		ScreenDraw.clickSound();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
			// Deliberately not the cell's own answer: a right click walks a value backwards, and there
			// is nothing to walk backwards on a track.
			return false;
		}

		if (forced()) {
			return true;
		}

		if (Minecraft.getInstance().hasShiftDown()) {
			this.dragging = false;
			this.keyboardDrag = false;
			if (originalValue()) {
				host().refresh();
			}

			ScreenDraw.clickSound();

			return true;
		}

		this.keyboardDrag = false;
		this.dragging = true;
		drag((int) event.x());
		ScreenDraw.clickSound();

		return true;
	}

	/**
	 * Return picks the handle up and puts it down again, and the arrows move it one value while it is
	 * up. That is the keyboard's whole way onto a track.
	 */
	@Override
	public boolean keyPressed(KeyEvent event) {
		if (forced()) {
			return event.isConfirmation();
		}

		if (event.isConfirmation()) {
			if (event.hasShiftDown()) {
				this.dragging = false;
				this.keyboardDrag = false;
				if (originalValue()) {
					host().refresh();
				}

				ScreenDraw.clickSound();

				return true;
			}

			if (this.dragging) {
				release();
			} else {
				this.dragging = true;
				this.keyboardDrag = true;
				ScreenDraw.clickSound();
			}

			return true;
		}

		if (this.dragging && this.keyboardDrag && (event.isLeft() || event.isRight())) {
			this.index = Mth.clamp(this.index + (event.isLeft() ? -1 : 1), 0, steps());
			updateLabels();
			queue();

			return true;
		}

		return false;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || !this.dragging || this.keyboardDrag) {
			return super.mouseReleased(event);
		}

		drag((int) event.x());
		release();

		return true;
	}
}
