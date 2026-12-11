package com.milad.micloner.stub;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Calculator used by the "calculator" disguise (v1.5.0 #39). Pure Java, unit-tested on the JVM.
 *
 * The grammar and the percent rules are ported from AOSP ExactCalculator {@code CalculatorExpr}
 * (Copyright 2015 The Android Open Source Project, Apache-2.0): recursive descent with
 * expr := term (('+'|'-') (percent | term))*, term := signedFactor (('×'|'÷') signedFactor | implicit factor)*,
 * signedFactor := '-'? suffix, suffix := primary '%'*, primary := number | '(' expr ')'.
 * "200+10%" is 220 and "200−10%" is 180 (the AOSP/Google rule for a bare number followed by % at the end of an
 * additive term); everywhere else % means ÷100. Arithmetic uses BigDecimal with 34 significant digits instead of
 * AOSP's constructive reals, which is exact for everything a four-function calculator can type.
 *
 * The editing model (what each key does to the text) follows AOSP's input rules: operators replace a trailing
 * operator, '−' is also a unary minus, one decimal point per number, the smart "( )" key closes when it can.
 * Internally: digits . + - * / % ( ) ; '-' doubles as unary minus.
 */
public final class CalcEngine {
    public static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal HUNDRED = new BigDecimal(100);
    public static final int MAX_LEN = 120;

    private final StringBuilder expr = new StringBuilder();
    /** true right after "=" produced a result: a digit then starts a new expression, an operator continues. */
    private boolean resultShown;

    public String raw() { return expr.toString(); }
    public boolean isResultShown() { return resultShown; }
    public boolean isEmpty() { return expr.length() == 0; }

    public void clear() { expr.setLength(0); resultShown = false; }

    public void setRaw(String s) { expr.setLength(0); expr.append(s); resultShown = false; }

    private char last() { return expr.length() == 0 ? 0 : expr.charAt(expr.length() - 1); }
    private static boolean isOp(char c) { return c == '+' || c == '-' || c == '*' || c == '/'; }
    private static boolean isDigit(char c) { return c >= '0' && c <= '9'; }

    private int openParens() {
        int n = 0;
        for (int i = 0; i < expr.length(); i++) { char c = expr.charAt(i); if (c == '(') n++; else if (c == ')') n--; }
        return n;
    }

    /** Start index of the number at the end of the expression, or -1. */
    private int lastNumberStart() {
        int i = expr.length();
        while (i > 0 && (isDigit(expr.charAt(i - 1)) || expr.charAt(i - 1) == '.')) i--;
        return i == expr.length() ? -1 : i;
    }

    public void digit(char d) {
        if (resultShown) { expr.setLength(0); resultShown = false; }
        if (expr.length() >= MAX_LEN) return;
        char l = last();
        if (l == ')' || l == '%') expr.append('*');
        // "0" followed by a digit replaces the leading zero of that number ("07" -> "7")
        int s = lastNumberStart();
        if (s >= 0 && expr.length() - s == 1 && expr.charAt(s) == '0') { expr.setCharAt(s, d); return; }
        expr.append(d);
    }

    public void point() {
        if (resultShown) { expr.setLength(0); resultShown = false; }
        if (expr.length() >= MAX_LEN) return;
        int s = lastNumberStart();
        if (s >= 0) {
            if (expr.indexOf(".", s) >= 0) return;
            expr.append('.');
            return;
        }
        char l = last();
        if (l == ')' || l == '%') expr.append('*');
        expr.append("0.");
    }

    /** op is one of + - * / */
    public void operator(char op) {
        resultShown = false;
        if (expr.length() >= MAX_LEN) return;
        char l = last();
        if (expr.length() == 0) { if (op == '-') expr.append('-'); return; }
        if (l == '(') { if (op == '-') expr.append('-'); return; }
        if (l == '.') expr.setLength(expr.length() - 1);
        l = last();
        if (isOp(l)) {
            // "×−" is allowed (unary minus); anything else replaces the trailing operator(s)
            if (op == '-' && (l == '*' || l == '/')) { expr.append('-'); return; }
            while (expr.length() > 0 && isOp(last())) expr.setLength(expr.length() - 1);
            if (expr.length() == 0 || last() == '(') { if (op == '-') expr.append('-'); return; }
        }
        expr.append(op);
    }

    public void percent() {
        resultShown = false;
        char l = last();
        if (isDigit(l) || l == ')' || l == '%') expr.append('%');
        else if (l == '.') { expr.setLength(expr.length() - 1); if (isDigit(last())) expr.append('%'); }
    }

    public void parens() {
        if (resultShown) resultShown = false;
        if (expr.length() >= MAX_LEN) return;
        char l = last();
        boolean canClose = openParens() > 0 && (isDigit(l) || l == ')' || l == '%' || l == '.');
        if (canClose) { if (l == '.') expr.setLength(expr.length() - 1); expr.append(')'); return; }
        if (isDigit(l) || l == ')' || l == '%' || l == '.') { if (l == '.') expr.setLength(expr.length() - 1); expr.append('*'); }
        expr.append('(');
    }

    public void openParen() {
        resultShown = false;
        char l = last();
        if (isDigit(l) || l == ')' || l == '%') expr.append('*');
        else if (l == '.') { expr.setLength(expr.length() - 1); expr.append('*'); }
        expr.append('(');
    }

    public void closeParen() {
        resultShown = false;
        char l = last();
        if (openParens() > 0 && (isDigit(l) || l == ')' || l == '%')) expr.append(')');
    }

    /** ± : negates the number (or bracket group) at the end; on an empty line starts with a minus. */
    public void negate() {
        resultShown = false;
        int s = lastNumberStart();
        int start;
        if (s >= 0) start = s;
        else if (last() == ')') {
            int depth = 0, i = expr.length() - 1;
            for (; i >= 0; i--) { char c = expr.charAt(i); if (c == ')') depth++; else if (c == '(') { depth--; if (depth == 0) break; } }
            if (i < 0) return;
            start = i;
        } else {
            char l = last();
            if (expr.length() == 0 || isOp(l) || l == '(') {
                if (l == '-' && (expr.length() == 1 || isOp(expr.charAt(expr.length() - 2)) || expr.charAt(expr.length() - 2) == '(')) expr.setLength(expr.length() - 1);
                else expr.append('-');
            }
            return;
        }
        // a unary minus right before the operand is removed; otherwise one is inserted
        if (start > 0 && expr.charAt(start - 1) == '-' && (start == 1 || isOp(expr.charAt(start - 2)) || expr.charAt(start - 2) == '(')) {
            expr.deleteCharAt(start - 1);
        } else if (start > 0 && expr.charAt(start - 1) == '-') {
            // binary minus: a − b  →  a + b
            expr.setCharAt(start - 1, '+');
        } else if (start > 0 && expr.charAt(start - 1) == '+') {
            expr.setCharAt(start - 1, '-');
        } else {
            expr.insert(start, '-');
        }
    }

    public void backspace() {
        if (resultShown) { resultShown = false; }
        if (expr.length() > 0) expr.setLength(expr.length() - 1);
    }

    /** Result of the current text for the live preview, or null when it is incomplete / an error. */
    public BigDecimal preview() {
        try {
            String s = completed(expr.toString());
            if (s == null) return null;
            return evaluate(s);
        } catch (CalcException e) {
            return null;
        }
    }

    /** "=" : replaces the expression with its result. @return the result, or throws. */
    public BigDecimal equalsKey() throws CalcException {
        String s = completed(expr.toString());
        if (s == null) throw new CalcException(CalcException.SYNTAX);
        BigDecimal v = evaluate(s);
        expr.setLength(0);
        expr.append(plain(v));
        resultShown = true;
        return v;
    }

    /** Trailing operator/point dropped and open parentheses closed; null when there is nothing to evaluate. */
    public static String completed(String s) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() > 0) {
            char c = b.charAt(b.length() - 1);
            if (isOp(c) || c == '.' || c == '(') b.setLength(b.length() - 1); else break;
        }
        if (b.length() == 0) return null;
        int open = 0;
        for (int i = 0; i < b.length(); i++) { char c = b.charAt(i); if (c == '(') open++; else if (c == ')') open--; }
        while (open-- > 0) b.append(')');
        return b.toString();
    }

    // ---- evaluator (AOSP CalculatorExpr grammar) ----------------------------------------------------------

    public static final class CalcException extends Exception {
        public static final int SYNTAX = 1, DIV_ZERO = 2, OVERFLOW = 3;
        public final int kind;
        CalcException(int kind) { super(kind == DIV_ZERO ? "division by zero" : kind == OVERFLOW ? "overflow" : "syntax"); this.kind = kind; }
    }

    public static BigDecimal evaluate(String s) throws CalcException {
        Parser p = new Parser(s);
        BigDecimal v = p.expr();
        if (p.pos != s.length()) throw new CalcException(CalcException.SYNTAX);
        if (v.abs().compareTo(new BigDecimal("1e9999")) > 0) throw new CalcException(CalcException.OVERFLOW);
        return v;
    }

    private static final class Parser {
        final String s; int pos;
        Parser(String s) { this.s = s; }
        char peek() { return pos < s.length() ? s.charAt(pos) : 0; }
        char peek(int k) { return pos + k < s.length() ? s.charAt(pos + k) : 0; }

        BigDecimal expr() throws CalcException {
            BigDecimal val = term();
            while (peek() == '+' || peek() == '-') {
                boolean plus = peek() == '+';
                pos++;
                int save = pos;
                if (isPercentTerm()) {
                    // a ± b%  →  a × (1 ± b/100)   (AOSP getPercentFactor)
                    BigDecimal b = number();
                    pos++; // '%'
                    BigDecimal f = BigDecimal.ONE.add((plus ? b : b.negate()).divide(HUNDRED, MC), MC);
                    val = val.multiply(f, MC);
                } else {
                    pos = save;
                    BigDecimal t = term();
                    val = plus ? val.add(t, MC) : val.subtract(t, MC);
                }
            }
            return val;
        }

        /** A plain number followed by '%' and then end, an additive operator or ')'. */
        boolean isPercentTerm() {
            int i = pos;
            int st = i;
            while (i < s.length() && (isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
            if (i == st || i >= s.length() || s.charAt(i) != '%') return false;
            i++;
            if (i == s.length()) return true;
            char c = s.charAt(i);
            return c == '+' || c == '-' || c == ')';
        }

        BigDecimal term() throws CalcException {
            BigDecimal val = signedFactor();
            while (true) {
                char c = peek();
                if (c == '*' || c == '/') {
                    pos++;
                    BigDecimal r = signedFactor();
                    if (c == '*') val = val.multiply(r, MC);
                    else {
                        if (r.signum() == 0) throw new CalcException(CalcException.DIV_ZERO);
                        val = val.divide(r, MC);
                    }
                } else if (c == '(' || isDigit(c) || c == '.') {
                    // implicit multiplication: 2(3), (1)(2)
                    val = val.multiply(signedFactor(), MC);
                } else return val;
            }
        }

        BigDecimal signedFactor() throws CalcException {
            if (peek() == '-') { pos++; return signedFactor().negate(); }
            if (peek() == '+') { pos++; return signedFactor(); }
            return suffix();
        }

        BigDecimal suffix() throws CalcException {
            BigDecimal v = primary();
            while (peek() == '%') { pos++; v = v.divide(HUNDRED, MC); }
            return v;
        }

        BigDecimal primary() throws CalcException {
            char c = peek();
            if (c == '(') {
                pos++;
                BigDecimal v = expr();
                if (peek() != ')') throw new CalcException(CalcException.SYNTAX);
                pos++;
                return v;
            }
            return number();
        }

        BigDecimal number() throws CalcException {
            int st = pos;
            while (pos < s.length() && (isDigit(s.charAt(pos)) || s.charAt(pos) == '.')) pos++;
            if (st == pos) throw new CalcException(CalcException.SYNTAX);
            String n = s.substring(st, pos);
            if (n.equals(".")) throw new CalcException(CalcException.SYNTAX);
            try { return new BigDecimal(n.endsWith(".") ? n + "0" : (n.startsWith(".") ? "0" + n : n)); }
            catch (NumberFormatException e) { throw new CalcException(CalcException.SYNTAX); }
        }
    }

    // ---- formatting ----------------------------------------------------------------------------------------

    /** Plain decimal text (no exponent unless huge), trailing zeros removed, 16 significant digits on screen. */
    public static String plain(BigDecimal v) { return format(v, 16); }

    public static String format(BigDecimal v, int digits) {
        if (v.signum() == 0) return "0";
        BigDecimal r = v.round(new MathContext(digits, RoundingMode.HALF_EVEN)).stripTrailingZeros();
        int exp = r.precision() - r.scale() - 1; // power of ten of the leading digit
        if (exp >= digits || exp < -7) {
            // scientific: 1.2345e20
            BigDecimal m = r.movePointLeft(exp).stripTrailingZeros();
            String ms = m.toPlainString();
            return ms + "e" + exp;
        }
        return r.toPlainString();
    }

    /** Display form: × ÷ − instead of * / -, optional thousands separators in each number. */
    public static String display(String raw, boolean grouping, char[] digitsMap) {
        StringBuilder out = new StringBuilder(raw.length() + 8);
        int i = 0;
        while (i < raw.length()) {
            char c = raw.charAt(i);
            if (isDigit(c)) {
                int st = i;
                while (i < raw.length() && isDigit(raw.charAt(i))) i++;
                String intPart = raw.substring(st, i);
                // only the integer part of a number is grouped
                boolean afterPoint = st > 0 && raw.charAt(st - 1) == '.';
                appendDigits(out, intPart, grouping && !afterPoint, digitsMap);
                continue;
            }
            switch (c) {
                case '*': out.append('×'); break;
                case '/': out.append('÷'); break;
                case '-': out.append('−'); break;
                case '.': out.append(digitsMap != null ? '٫' : '.'); break;
                default: out.append(c);
            }
            i++;
        }
        return out.toString();
    }

    private static void appendDigits(StringBuilder out, String d, boolean grouping, char[] map) {
        int n = d.length();
        for (int k = 0; k < n; k++) {
            char c = d.charAt(k);
            out.append(map != null ? map[c - '0'] : c);
            int rem = n - k - 1;
            if (grouping && rem > 0 && rem % 3 == 0) out.append(map != null ? '٬' : ',');
        }
    }

    /** True when the expression is only digits (a possible unlock code). */
    public static boolean isCode(String raw) {
        if (raw.length() < 4 || raw.length() > 16) return false;
        for (int i = 0; i < raw.length(); i++) if (!isDigit(raw.charAt(i))) return false;
        return true;
    }
}
