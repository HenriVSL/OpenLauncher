package org.openlauncher.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.openlauncher.search.logic.Calculator

class CalculatorTest {
    private fun eq(expected: Double, s: String) = assertEquals(s, expected, Calculator.evaluate(s)!!, 1e-9)

    @Test fun basics() {
        eq(84.0, "12*7")
        eq(84.0, "12 × 7")
        eq(84.0, "12x7")
        eq(3.0, "1+2")
        eq(-1.0, "1-2")
        eq(-1.0, "1−2")
        eq(2.5, "5/2")
        eq(2.5, "5÷2")
    }

    @Test fun precedence() {
        eq(14.0, "2+3*4")
        eq(20.0, "(2+3)*4")
        eq(10.0, "2*3+4")
        eq(5.0, "10-2-3")
        eq(1.0, "8/4/2")
    }

    @Test fun powers() {
        eq(512.0, "2^3^2")
        eq(-4.0, "-2^2")
        eq(4.0, "(-2)^2")
        eq(0.5, "2^-1")
        eq(8.0, "2**3")
    }

    @Test fun unaryMinus() {
        eq(-5.0, "-5")
        eq(5.0, "--5")
        eq(-6.0, "-2*3")
        eq(6.0, "-2*-3")
        eq(1.0, "3+-2")
    }

    @Test fun decimals() {
        eq(0.3, "0.1+0.2")
        eq(3.5, "1,5+2")
        eq(0.75, ".5+.25")
        eq(1500.0, "1.5e3")
    }

    @Test fun percent() {
        eq(0.5, "50%")
        eq(220.0, "200+10%")
        eq(180.0, "200-10%")
        eq(20.0, "200*10%")
        eq(1.0, "10%3")
    }

    @Test fun parenthesesFunctionsAndImplicitMultiplication() {
        eq(14.0, "2(3+4)")
        eq(6.0, "(1+2)(1+1)")
        eq(9.0, "((1+2))*3")
        eq(14.0, "2*(3+4")
        eq(4.0, "sqrt(16)")
        eq(6.0, "3√4")
        eq(Math.PI * 2, "2*pi")
    }

    @Test fun invalid() {
        assertNull(Calculator.evaluate(""))
        assertNull(Calculator.evaluate("1/0"))
        assertNull(Calculator.evaluate("2+"))
        assertNull(Calculator.evaluate("*3"))
        assertNull(Calculator.evaluate("hello"))
        assertNull(Calculator.evaluate("(1+2))"))
        assertNull(Calculator.evaluate("sqrt(-1)"))
        assertNull(Calculator.evaluate("1 2"))
    }

    @Test fun resultForNeedsAnOperator() {
        assertEquals(84.0, Calculator.resultFor("12*7")!!, 1e-9)
        assertNull(Calculator.resultFor("12"))
        assertNull(Calculator.resultFor("-5"))
        assertNull(Calculator.resultFor("(5)"))
        assertNull(Calculator.resultFor("calculator"))
        assertNull(Calculator.resultFor("12:30"))
        assertEquals(-3.0, Calculator.resultFor("-5+2")!!, 1e-9)
    }

    @Test fun format() {
        assertEquals("84", Calculator.format(84.0))
        assertEquals("0.3", Calculator.format(0.1 + 0.2))
        assertEquals("-2.5", Calculator.format(-2.5))
        assertEquals("0.333333333333", Calculator.format(1.0 / 3))
        assertEquals("1e15", Calculator.format(1e15))
        assertEquals("1.5e-10", Calculator.format(1.5e-10))
        assertEquals("0", Calculator.format(0.0))
        assertEquals("123456789", Calculator.format(123456789.0))
    }
}
