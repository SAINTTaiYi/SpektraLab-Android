package app.spektralab.compat;

import java.util.List;
import java.util.Map;

public final class JsonTest {
    public static void main(String[] args) throws Exception {
        final Map<String, Object> m = Json.obj(Json.parse(
                "{\"a\":1,\"b\":[true,null,\"x\\n\\u4e2d\"],\"c\":1.5,\"d\":{}}"));
        Assert.eq(Json.num(m.get("a")), 1d, "int");
        final List<Object> b = Json.arr(m.get("b"));
        Assert.eq(b.size(), 3, "array size");
        Assert.eq(b.get(0), Boolean.TRUE, "true");
        Assert.eq(b.get(1), null, "null");
        Assert.eq(b.get(2), "x\n中", "escapes");
        Assert.eq(Json.num(m.get("c")), 1.5d, "double");
        Assert.eq(Json.obj(m.get("d")).size(), 0, "empty object");

        final String printed = Json.write(m);
        final Map<String, Object> again = Json.obj(Json.parse(printed));
        Assert.eq(Json.str(Json.arr(again.get("b")).get(2)), "x\n中", "roundtrip");

        Assert.fails(() -> Json.parse("{\"a\":1} x"), "trailing data");
        Assert.fails(() -> Json.parse("{\"a\":}"), "missing value");
        final StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 40; ++i) deep.append('[');
        for (int i = 0; i < 40; ++i) deep.append(']');
        final String deepText = deep.toString();
        Assert.fails(() -> Json.parse(deepText), "nesting limit");

        System.out.println("  JsonTest: " + Assert.checks + " checks");
    }
}
