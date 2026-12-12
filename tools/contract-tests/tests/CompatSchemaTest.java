package app.spektralab.compat;

public final class CompatSchemaTest {
    public static void main(String[] args) throws Exception {
        Assert.fails(() -> CompatSchema.parse("{\"schema\":2,\"rev\":1}"), "schema must be 1");
        Assert.fails(() -> CompatSchema.parse("{\"schema\":1,\"rev\":1,\"rules\":{}}"),
                "rules must be an array");
        Assert.fails(() -> CompatSchema.parse("not json"), "not json");

        final StringBuilder many = new StringBuilder("{\"schema\":1,\"rev\":1,\"rules\":[");
        for (int i = 0; i < 129; ++i) {
            if (i > 0) many.append(',');
            many.append("{\"id\":\"r").append(i).append("\",\"domain\":\"media\",\"match\":{},"
                    + "\"set\":{\"media.live.maxClipEdge\":1440}}");
        }
        many.append("]}");
        final String manyText = many.toString();
        Assert.fails(() -> CompatSchema.parse(manyText), "rule count limit");

        final StringBuilder huge = new StringBuilder("{\"schema\":1,\"rev\":1,\"pad\":\"");
        for (int i = 0; i < 70000; ++i) huge.append('a');
        huge.append("\"}");
        final String hugeText = huge.toString();
        Assert.fails(() -> CompatSchema.parse(hugeText), "size limit");

        final CompatSchema.Parsed p = CompatSchema.parse("");
        Assert.eq(p.rules.size(), 0, "empty text is empty config");
        Assert.eq(p.rev, 0L, "empty rev");

        // A domain mismatch and an unknown key are notes, not failures.
        final CompatSchema.Parsed q = CompatSchema.parse("{\"schema\":1,\"rev\":2,\"rules\":["
                + "{\"id\":\"n\",\"domain\":\"ui\",\"match\":{},\"set\":{"
                + "\"ui.hdrWindow\":false,\"storage.pending\":false,\"nope\":1}}]}");
        Assert.eq(q.rules.size(), 1, "rule survives partial drops");
        Assert.eq(q.rules.get(0).set.size(), 1, "only the ui key remains");
        Assert.eq(q.notes.size(), 2L, "two notes (domain + unknown)");
        System.out.println("  CompatSchemaTest: " + Assert.checks + " checks");
    }
}
