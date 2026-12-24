import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code @Synchronized fun …} of the JVM, which Kotlin/Native does not have, written as the lock it is: the function's body
 * inside {@code synchronized(this) { … }}. The shared files stay as they are; the iPhone compiles this copy of the ones
 * that have it, with the same lines, so an error is still at the line it says.
 */
public final class Locks {
    private static final Pattern MARK = Pattern.compile("@Synchronized\\b");
    private static final String LOCK = "com.xlollx.songport.ios.Monitor";

    public static String wrap(String s) {
        StringBuilder out = new StringBuilder();
        int at = 0;
        Matcher m = MARK.matcher(s);
        while (m.find(at)) {
            out.append(s, at, m.start());
            int fun = s.indexOf("fun ", m.end());
            int list = open(s, s.indexOf('(', fun));
            // After the parameters: the return type, then "{" or "=".
            int body = list;
            while (s.charAt(body) != '{' && s.charAt(body) != '=') body = "([<".indexOf(s.charAt(body)) >= 0 && s.charAt(body) == '(' ? open(s, body) : body + 1;
            out.append(s, m.end(), body);
            if (s.charAt(body) == '{') {
                int end = open(s, body);
                out.append("{ ").append(LOCK).append(".enter(this); try {").append(s, body + 1, end - 1).append("} finally { ").append(LOCK).append(".exit(this) } }");
                at = end;
            } else {
                int end = expression(s, body + 1);
                out.append("= run { ").append(LOCK).append(".enter(this); try {").append(s, body + 1, end).append(" } finally { ").append(LOCK).append(".exit(this) } }");
                at = end;
            }
        }
        return out.append(s.substring(at)).toString();
    }

    /** The end of an expression: a line's end outside every bracket, when the next line does not go on with it. */
    private static int expression(String s, int from) {
        int i = from;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '(' || c == '{' || c == '[') { i = open(s, i); continue; }
            if (c == '"') { i = text(s, i); continue; }
            if (c == '\'') { i = letter(s, i); continue; }
            if (c == '/' && s.startsWith("//", i)) { int end = s.indexOf('\n', i); if (goesOn(s, i, end)) { i = end; continue; } return i; }
            if (c == '\n' && !goesOn(s, i, i)) return i;
            i++;
        }
        return i;
    }

    private static boolean goesOn(String s, int before, int line) {
        int b = before - 1; while (Character.isWhitespace(s.charAt(b))) b--;
        if ("=.,+-*/&|:<".indexOf(s.charAt(b)) >= 0) return true;
        int n = line; while (n < s.length() && Character.isWhitespace(s.charAt(n))) n++;
        return s.startsWith(".", n) || s.startsWith("?.", n) || s.startsWith("?:", n) || s.startsWith("else", n);
    }

    /** Just past the bracket that closes the one at [i]. */
    private static int open(String s, int i) {
        int deep = 0;
        while (true) {
            char c = s.charAt(i);
            if (c == '"') { i = text(s, i); continue; }
            if (c == '\'') { i = letter(s, i); continue; }
            if (s.startsWith("//", i)) { i = s.indexOf('\n', i); continue; }
            if (s.startsWith("/*", i)) { i = s.indexOf("*/", i) + 2; continue; }
            if (c == '(' || c == '{' || c == '[') deep++;
            if (c == ')' || c == '}' || c == ']') if (--deep == 0) return i + 1;
            i++;
        }
    }

    private static int letter(String s, int i) { return s.charAt(i + 1) == '\\' ? s.indexOf('\'', i + 3) + 1 : i + 3; }

    /** Just past a text, with what is inside its ${…}. */
    private static int text(String s, int i) {
        boolean raw = s.startsWith("\"\"\"", i);
        i += raw ? 3 : 1;
        while (true) {
            if (s.startsWith("${", i)) { i = open(s, i + 1); continue; }
            if (raw) { if (s.startsWith("\"\"\"", i)) { i += 3; while (i < s.length() && s.charAt(i) == '"') i++; return i; } }
            else if (s.charAt(i) == '\\') { i += 2; continue; }
            else if (s.charAt(i) == '"') return i + 1;
            i++;
        }
    }
}
