package dev.vitrail.pack.target;

import dev.vitrail.pack.program.ChainFilter;
import dev.vitrail.pack.source.OpenedPack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ShadowCompositeTest {
	@TempDir Path pack;

	@Test
	void standaloneComputeReadsThePublishedShadowHalfAsAnImage() throws IOException {
		Path shaders = Files.createDirectories(this.pack.resolve("shaders"));
		Files.writeString(shaders.resolve("shadowcomp.vsh"), "#version 430\nvoid main() {}");
		Files.writeString(shaders.resolve("shadowcomp.fsh"),
				"#version 430\n/* RENDERTARGETS: 1 */\nvoid main() {}");
		Files.writeString(shaders.resolve("shadowcomp2.csh"),
				"#version 430\nlayout(rgba8) uniform readonly image2D shadowcolorimg1;\nvoid main() {}");
		try (OpenedPack opened = OpenedPack.open(this.pack, Map.of(), "")) {
			TargetPlan plan = TargetPlan.build(opened.source(), opened.options(), opened.settings(),
					opened.properties(), "world0", ChainFilter.ALL);
			assertEquals(List.of("shadowcomp"), plan.shadowSchedule().steps().stream()
					.map(TargetSchedule.Bound::program).toList());
			assertEquals(Set.of(1), plan.shadowStored());
			assertEquals(TargetSchedule.Side.ALT, plan.shadowSchedule().passing("shadowcomp2").orElseThrow().read(1));
			assertFalse(plan.schedule().doubled().contains(1));
		}
	}
}
