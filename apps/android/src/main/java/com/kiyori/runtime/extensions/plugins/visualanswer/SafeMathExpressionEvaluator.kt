package com.kiyori.runtime.extensions.plugins.visualanswer

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

/**
 * Pure Kotlin bounded recursive-descent arithmetic evaluator for native interactive calculator cards.
 *
 * Security invariants:
 * - Zero JS, zero reflection, zero arbitrary code execution.
 * - Strict operator/function whitelist: `+ - * / ^ ( )` and
 *   `pow, sqrt, abs, min, max, round, floor, ceil, ln, log10`.
 * - Hard bounds on expression length (256 chars), token count (128), and recursion depth (24).
 * - Rejects NaN, Infinity, division by zero, and unknown identifiers cleanly via [Result.failure].
 */
object SafeMathExpressionEvaluator {
    private const val MAX_EXPR_LENGTH = 256
    private const val MAX_TOKENS = 128
    private const val MAX_DEPTH = 24

    fun evaluate(expression: String, variables: Map<String, Double>): Result<Double> {
        if (expression.isBlank() || expression.length > MAX_EXPR_LENGTH) {
            return Result.failure(IllegalArgumentException("Expression empty or exceeds length limit"))
        }
        return runCatching {
            val tokens = tokenize(expression)
            val parser = Parser(tokens, variables)
            val value = parser.parseExpression(0)
            if (!parser.isAtEnd()) {
                throw IllegalArgumentException("Unexpected trailing token")
            }
            if (!value.isFinite()) {
                throw ArithmeticException("Non-finite result")
            }
            value
        }
    }

    private sealed interface Token {
        data class NumberLit(val value: Double) : Token
        data class Ident(val name: String) : Token
        data class Op(val ch: Char) : Token
        data object LParen : Token
        data object RParen : Token
        data object Comma : Token
    }

    private fun tokenize(expr: String): List<Token> {
        val out = ArrayList<Token>(32)
        var i = 0
        val n = expr.length
        while (i < n) {
            if (out.size >= MAX_TOKENS) {
                throw IllegalArgumentException("Expression exceeds token limit")
            }
            val ch = expr[i]
            when {
                ch.isWhitespace() -> i++
                ch in "+-*/^" -> {
                    out += Token.Op(ch)
                    i++
                }
                ch == '(' -> {
                    out += Token.LParen
                    i++
                }
                ch == ')' -> {
                    out += Token.RParen
                    i++
                }
                ch == ',' -> {
                    out += Token.Comma
                    i++
                }
                ch.isDigit() || ch == '.' -> {
                    val start = i
                    var seenDot = false
                    while (i < n && (expr[i].isDigit() || (expr[i] == '.' && !seenDot))) {
                        if (expr[i] == '.') seenDot = true
                        i++
                    }
                    if (i < n && (expr[i] == 'e' || expr[i] == 'E')) {
                        i++
                        if (i < n && (expr[i] == '+' || expr[i] == '-')) i++
                        val exponentStart = i
                        while (i < n && expr[i].isDigit()) i++
                        require(i > exponentStart) { "Missing exponent digits" }
                    }
                    val num = expr.substring(start, i).toDoubleOrNull()
                        ?: throw IllegalArgumentException("Invalid number literal")
                    if (!num.isFinite()) throw IllegalArgumentException("Non-finite literal")
                    out += Token.NumberLit(num)
                }
                ch.isLetter() || ch == '_' -> {
                    val start = i
                    while (i < n && (expr[i].isLetterOrDigit() || expr[i] == '_')) i++
                    out += Token.Ident(expr.substring(start, i))
                }
                else -> throw IllegalArgumentException("Unsupported character: '$ch'")
            }
        }
        return out
    }

    private class Parser(
        private val tokens: List<Token>,
        private val variables: Map<String, Double>,
    ) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= tokens.size

        // Count nested syntax (parentheses, function calls, signs and powers), not
        // transitions between precedence levels for the same token.
        fun parseExpression(depth: Int): Double {
            checkDepth(depth)
            var left = parseTerm(depth)
            while (!isAtEnd()) {
                val tok = tokens[pos]
                if (tok is Token.Op && (tok.ch == '+' || tok.ch == '-')) {
                    pos++
                    val right = parseTerm(depth)
                    left = if (tok.ch == '+') left + right else left - right
                    checkFinite(left)
                } else {
                    break
                }
            }
            return left
        }

        private fun parseTerm(depth: Int): Double {
            checkDepth(depth)
            var left = parseUnary(depth)
            while (!isAtEnd()) {
                val tok = tokens[pos]
                if (tok is Token.Op && (tok.ch == '*' || tok.ch == '/')) {
                    pos++
                    val right = parseUnary(depth)
                    if (tok.ch == '/') {
                        if (right == 0.0) throw ArithmeticException("Division by zero")
                        left /= right
                    } else {
                        left *= right
                    }
                    checkFinite(left)
                } else {
                    break
                }
            }
            return left
        }

        private fun parsePower(depth: Int): Double {
            checkDepth(depth)
            // Exponentiation binds tighter than a leading sign. Re-enter unary only on
            // the right, so both -2^2 and 2^-2 follow mathematical notation.
            val base = parsePrimary(depth)
            if (!isAtEnd()) {
                val tok = tokens[pos]
                if (tok is Token.Op && tok.ch == '^') {
                    pos++
                    val exp = parseUnary(depth + 1)
                    val res = base.pow(exp)
                    checkFinite(res)
                    return res
                }
            }
            return base
        }

        private fun parseUnary(depth: Int): Double {
            checkDepth(depth)
            if (!isAtEnd()) {
                val tok = tokens[pos]
                if (tok is Token.Op && (tok.ch == '+' || tok.ch == '-')) {
                    pos++
                    val v = parseUnary(depth + 1)
                    return if (tok.ch == '-') -v else v
                }
            }
            return parsePower(depth)
        }

        private fun parsePrimary(depth: Int): Double {
            checkDepth(depth)
            if (isAtEnd()) throw IllegalArgumentException("Unexpected end of expression")
            return when (val tok = tokens[pos++]) {
                is Token.NumberLit -> tok.value
                is Token.LParen -> {
                    val value = parseExpression(depth + 1)
                    if (isAtEnd() || tokens[pos] !is Token.RParen) {
                        throw IllegalArgumentException("Missing closing parenthesis")
                    }
                    pos++
                    value
                }
                is Token.Ident -> {
                    if (!isAtEnd() && tokens[pos] is Token.LParen) {
                        pos++ // consume '('
                        val args = ArrayList<Double>(2)
                        if (isAtEnd() || tokens[pos] !is Token.RParen) {
                            while (true) {
                                args += parseExpression(depth + 1)
                                if (!isAtEnd() && tokens[pos] is Token.Comma) {
                                    pos++
                                } else {
                                    break
                                }
                            }
                        }
                        if (isAtEnd() || tokens[pos] !is Token.RParen) {
                            throw IllegalArgumentException("Missing closing parenthesis in function call")
                        }
                        pos++
                        evalFunction(tok.name.lowercase(), args)
                    } else {
                        val value = variables[tok.name]
                            ?: throw IllegalArgumentException("Unknown variable: ${tok.name}")
                        checkFinite(value)
                        value
                    }
                }
                else -> throw IllegalArgumentException("Unexpected token: $tok")
            }
        }

        private fun evalFunction(name: String, args: List<Double>): Double {
            val result =
                when (name) {
                    "pow" -> {
                        require(args.size == 2) { "pow requires 2 arguments" }
                        args[0].pow(args[1])
                    }
                    "sqrt" -> {
                        require(args.size == 1 && args[0] >= 0.0) { "sqrt requires 1 non-negative argument" }
                        sqrt(args[0])
                    }
                    "abs" -> {
                        require(args.size == 1) { "abs requires 1 argument" }
                        abs(args[0])
                    }
                    "min" -> {
                        require(args.size == 2) { "min requires 2 arguments" }
                        min(args[0], args[1])
                    }
                    "max" -> {
                        require(args.size == 2) { "max requires 2 arguments" }
                        max(args[0], args[1])
                    }
                    "round" -> {
                        require(args.size == 1) { "round requires 1 argument" }
                        round(args[0])
                    }
                    "floor" -> {
                        require(args.size == 1) { "floor requires 1 argument" }
                        floor(args[0])
                    }
                    "ceil" -> {
                        require(args.size == 1) { "ceil requires 1 argument" }
                        ceil(args[0])
                    }
                    "ln" -> {
                        require(args.size == 1 && args[0] > 0.0) { "ln requires 1 positive argument" }
                        ln(args[0])
                    }
                    "log10" -> {
                        require(args.size == 1 && args[0] > 0.0) { "log10 requires 1 positive argument" }
                        log10(args[0])
                    }
                    else -> throw IllegalArgumentException("Function not allowed: $name")
                }
            checkFinite(result)
            return result
        }

        private fun checkDepth(depth: Int) {
            if (depth > MAX_DEPTH) throw IllegalArgumentException("Expression depth limit exceeded")
        }

        private fun checkFinite(value: Double) {
            if (!value.isFinite()) throw ArithmeticException("Non-finite arithmetic result")
        }
    }
}
