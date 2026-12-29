package com.tijori.app

import com.tijori.app.data.applyAmountCalcKey
import com.tijori.app.data.evaluateAmountExpr
import com.tijori.app.data.formatAmountExprPreview
import com.tijori.app.data.formatAmountExprResult
import com.tijori.app.data.hasMathOperator
import com.tijori.app.data.normalizeAmountExpr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage22AmountCalculatorTest {

    @Test
    fun `space acts as plus continuously across numbers`() {
        assertEquals("10+20", normalizeAmountExpr("10 20"))
        assertEquals(30.0, evaluateAmountExpr("10 20")!!, 0.001)
        assertEquals(60.0, evaluateAmountExpr("10 20 30")!!, 0.001)
        assertEquals(100.0, evaluateAmountExpr("10   20  30 40")!!, 0.001)
        assertEquals(30.0, evaluateAmountExpr("10 20 ")!!, 0.001)
        assertEquals(10.0, evaluateAmountExpr("10 ")!!, 0.001)
        assertEquals(30.75, evaluateAmountExpr("10.5 20.25")!!, 0.001)
        assertEquals(1500.0, evaluateAmountExpr("1,200 300")!!, 0.001)
        assertEquals(10.0, evaluateAmountExpr("-10 20")!!, 0.001)
    }

    @Test
    fun `subtraction multiplication division and mixed expressions work accurately`() {
        assertEquals("10-20", normalizeAmountExpr("10 -20"))
        assertEquals(-10.0, evaluateAmountExpr("10 -20")!!, 0.001)
        assertEquals(-10.0, evaluateAmountExpr("10 - 20")!!, 0.001)
        assertEquals(25.0, evaluateAmountExpr("10 20 -5")!!, 0.001)

        assertEquals(200.0, evaluateAmountExpr("10*20")!!, 0.001)
        assertEquals(200.0, evaluateAmountExpr("10 * 20")!!, 0.001)
        assertEquals(200.0, evaluateAmountExpr("10×20")!!, 0.001)
        assertEquals(200.0, evaluateAmountExpr("10x20")!!, 0.001)

        assertEquals(5.0, evaluateAmountExpr("10/2")!!, 0.001)
        assertEquals(5.0, evaluateAmountExpr("10 / 2")!!, 0.001)
        assertEquals(5.0, evaluateAmountExpr("10÷2")!!, 0.001)
        assertNull(evaluateAmountExpr("10/0"))

        assertEquals(50.0, evaluateAmountExpr("10 20*2")!!, 0.001)
        assertEquals(60.0, evaluateAmountExpr("(10 20)*2")!!, 0.001)
        assertEquals(100.0, evaluateAmountExpr("(10 20) (30 40)")!!, 0.001)
    }

    @Test
    fun `operator detection and live preview formatting`() {
        assertTrue(hasMathOperator("10 20"))
        assertTrue(hasMathOperator("10 -20"))
        assertTrue(hasMathOperator("10*20"))
        assertTrue(hasMathOperator("10/2"))
        assertFalse(hasMathOperator("100"))
        assertFalse(hasMathOperator("10 "))
        assertFalse(hasMathOperator("-10"))

        assertEquals("10 + 20 = Rs. 30", formatAmountExprPreview("10 20"))
        assertEquals("= -Rs. 10", formatAmountExprPreview("10 -20"))
        assertEquals("= Rs. 200", formatAmountExprPreview("10*20"))
        assertEquals("= Rs. 5", formatAmountExprPreview("10/2"))
        assertNull(formatAmountExprPreview("250"))
        assertNotNull(formatAmountExprPreview("10 20 -5"))
    }

    @Test
    fun `calculator keypad helper builds and evaluates expressions cleanly`() {
        var expr = ""
        expr = applyAmountCalcKey(expr, "1")
        expr = applyAmountCalcKey(expr, "0")
        expr = applyAmountCalcKey(expr, "SPACE")
        expr = applyAmountCalcKey(expr, "2")
        expr = applyAmountCalcKey(expr, "0")
        assertEquals("10 20", expr)
        expr = applyAmountCalcKey(expr, "=")
        assertEquals("30", expr)

        expr = applyAmountCalcKey(expr, "*")
        expr = applyAmountCalcKey(expr, "2")
        expr = applyAmountCalcKey(expr, "=")
        assertEquals("60", expr)

        expr = applyAmountCalcKey(expr, "⌫")
        assertEquals("6", expr)
        expr = applyAmountCalcKey(expr, "C")
        assertEquals("", expr)

        // Decimal guard prevents double dot in same operand, allows dot in next operand
        var d = applyAmountCalcKey("10.5", ".")
        assertEquals("10.5", d)
        d = applyAmountCalcKey(d, "SPACE")
        d = applyAmountCalcKey(d, ".")
        assertEquals("10.5 0.", d)

        // Trailing space followed by minus produces clean subtraction
        var sub = applyAmountCalcKey("10 ", "-")
        sub = applyAmountCalcKey(sub, "2")
        sub = applyAmountCalcKey(sub, "0")
        assertEquals("-10", applyAmountCalcKey(sub, "="))

        assertEquals("2.5", formatAmountExprResult(2.50))
        assertEquals("30", formatAmountExprResult(30.0))
    }
}
