package dev.vitrail.uniform.expr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.vitrail.uniform.expr.kroppeb.stareval.expression.VariableExpression;
import dev.vitrail.uniform.expr.kroppeb.stareval.function.BasicFunctionContext;
import dev.vitrail.uniform.expr.kroppeb.stareval.function.FunctionReturn;
import dev.vitrail.uniform.expr.kroppeb.stareval.function.Type;
import dev.vitrail.uniform.expr.kroppeb.stareval.parser.Parser;
import dev.vitrail.uniform.expr.kroppeb.stareval.resolver.ExpressionResolver;

import org.joml.Vector2f;
import org.junit.jupiter.api.Test;

class ExprFunctionsTest {

	private final BasicFunctionContext context = new BasicFunctionContext();

	private FunctionReturn evaluate(String text, Type type) throws Exception {
		var resolver = new ExpressionResolver(ExprFunctions.functions, name -> "counted".equals(name) ? Type.Int : null);
		var expression = resolver.resolveExpression(type, Parser.parse(text, ExprGrammar.options));
		FunctionReturn result = new FunctionReturn();
		expression.evaluateTo(this.context, result);
		return result;
	}

	@Test
	void variadicFunctionsReadEveryArgument() throws Exception {
		assertEquals(1, evaluate("min(8,5,1)", Type.Int).intReturn);
		assertEquals(8, evaluate("max(1,5,8)", Type.Int).intReturn);
		assertEquals(-1.5F, evaluate("min(4.5,2.5,-1.5)", Type.Float).floatReturn);
		assertEquals(7.5F, evaluate("max(1.5,2.5,7.5)", Type.Float).floatReturn);
	}

	@Test
	void evaluatesOnlyTheSelectedBranch() throws Exception {
		int[] hits = {0};
		this.context.setVariable("counted", (VariableExpression) (ctx, result) -> {
			hits[0]++;
			result.intReturn = 17;
		});
		assertEquals(4, evaluate("if(0>1,3,1>0,4,counted)", Type.Int).intReturn);
		assertEquals(0, hits[0]);
		assertEquals(17, evaluate("if(0>1,3,1>2,4,counted)", Type.Int).intReturn);
		assertEquals(1, hits[0]);
	}

	@Test
	void keepsSiblingVectorResultsIndependent() throws Exception {
		assertEquals(new Vector2f(16, 20),
				evaluate("(vec2(1,2)+vec2(3,4))+(vec2(5,6)+vec2(7,8))", VectorType.VEC2).objectReturn);
		assertTrue(evaluate("vec2(-0.0,1)==vec2(0.0,1)", Type.Boolean).booleanReturn);
		assertTrue(evaluate("vec2(1,2)==vec2(1,2)", Type.Boolean).booleanReturn);
		assertTrue(evaluate("vec3(1,2,3)!=vec3(1,2,4)", Type.Boolean).booleanReturn);
		assertTrue(evaluate("ivec2(1,2)!=ivec2(1,3)", Type.Boolean).booleanReturn);
		assertEquals(3, evaluate("ivec2(3,5).x", Type.Int).intReturn);
		assertEquals(5F, evaluate("vec2(3,5).y", Type.Float).floatReturn);
	}

	@Test
	void acceptsSignedExponentsAndPreservesSmallRemainders() throws Exception {
		assertEquals(0.001F, evaluate("1e-3", Type.Float).floatReturn);
		assertEquals(100F, evaluate("1E+2", Type.Float).floatReturn);
		assertEquals(3, evaluate("round(2.7)", Type.Int).intReturn);
		assertEquals(16777217, evaluate("int(16777217)", Type.Int).intReturn);
		assertEquals(3, evaluate("int(3.8)", Type.Int).intReturn);
		assertEquals(1F, evaluate("fmod(1.0,1e20)", Type.Float).floatReturn);
		assertEquals(4F, evaluate("fmod(-1.0,5.0)", Type.Float).floatReturn);
	}
}
