package com.tijori.app

import com.tijori.app.data.applyLiveAmountExpr
import com.tijori.app.data.evaluateAmountExpr
import com.tijori.app.data.formatAmountExprPreview
import com.tijori.app.data.formatAmountExprResult
import com.tijori.app.data.hasMathOperator
import com.tijori.app.data.normalizeAmountExpr
import com.tijori.app.data.resolveAmountExprOnBlur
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
        assertEquals(120.0, evaluateAmountExpr("90 30")!!, 0.001)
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
    fun `auto replace collapses expressions on space equals and blur`() {
        // Multi-digit typing stays intact until trailing space
        assertEquals("90 ", applyLiveAmountExpr("90", "90 "))
        assertEquals("90 3", applyLiveAmountExpr("90 ", "90 3"))
        assertEquals("90 30", applyLiveAmountExpr("90 3", "90 30"))

        // Trailing space after complete expression auto-replaces and keeps chaining
        assertEquals("120 ", applyLiveAmountExpr("90 30", "90 30 "))
        assertEquals("100 ", applyLiveAmountExpr("120 -20", "120 -20 "))
        assertEquals("200 ", applyLiveAmountExpr("100 *2", "100 *2 "))
        assertEquals("100 ", applyLiveAmountExpr("200 /2", "200 /2 "))

        // "=" replaces immediately without trailing space
        assertEquals("120", applyLiveAmountExpr("90 30", "90 30="))

        // Blur / Next / Done resolves right inside the field
        assertEquals("120", resolveAmountExprOnBlur("90 30"))
        assertEquals("-10", resolveAmountExprOnBlur("10 -20"))
        assertEquals("200", resolveAmountExprOnBlur("10*20"))
        assertEquals("5", resolveAmountExprOnBlur("10/2"))
        assertEquals("250", resolveAmountExprOnBlur("250"))
        assertEquals("", resolveAmountExprOnBlur("   "))

        assertEquals("2.5", formatAmountExprResult(2.50))
        assertEquals("30", formatAmountExprResult(30.0))
    }
}
