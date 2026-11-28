package dev.vitrail.uniform.expr.kroppeb.stareval.element.tree;

import dev.vitrail.uniform.expr.kroppeb.stareval.element.AccessibleExpressionElement;
import dev.vitrail.uniform.expr.kroppeb.stareval.element.ExpressionElement;

import java.util.List;

public record FunctionCall(String id, List<? extends ExpressionElement> args) implements AccessibleExpressionElement {


	@Override
	public String toString() {
		return "FunctionCall{" + this.id + " {" + this.args + "} }";
	}
}
