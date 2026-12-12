package app.spektralab.compat;

/** Tiny assertion kit: the contract tests run as plain main() classes. */
public final class Assert {
    private Assert() {}
    public static int checks;

    public static void ok(boolean v, String what) {
        ++checks;
        if (!v) throw new AssertionError(what);
    }

    public static void eq(Object a, Object b, String what) {
        ++checks;
        if (a == null ? b != null : !a.equals(b)) {
            throw new AssertionError(what + ": expected <" + b + "> got <" + a + ">");
        }
    }

    public static void eq(long a, long b, String what) { eq(Long.valueOf(a), Long.valueOf(b), what); }

    public interface Thrower { void run() throws Exception; }

    public static void fails(Thrower t, String what) {
        ++checks;
        try {
            t.run();
        } catch (Exception expected) {
            return;
        }
        throw new AssertionError(what + ": expected a failure");
    }
}
