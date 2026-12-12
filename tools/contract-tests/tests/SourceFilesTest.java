/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class SourceFilesTest {
    private static int checks;
    private static void check(boolean value, String what) {
        checks++;
        if (!value) throw new AssertionError(what);
    }
    private static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private static ByteArrayInputStream input(String s) { return new ByteArrayInputStream(bytes(s)); }
    private static String text(File f) throws IOException { return Files.readString(f.toPath()); }
    private static final String A = "content://fixture/storage/A";
    private static final String B = "content://fixture/storage/B";
    private static final String NAME = "DSC001.ARW";

    static void identity(File dir) throws Exception {
        File legacy = new File(dir, NAME);
        Files.write(legacy.toPath(), bytes("legacy-not-attributable"));
        File a = SourceFiles.cached(dir,A,NAME,4,()->input("RAWA"));
        File b = SourceFiles.cached(dir,B,NAME,4,()->input("RAWB"));
        check(a.getName().equals(NAME) && b.getName().equals(NAME) && !a.equals(b), "same basename and size are not the same photo");
        check(text(a).equals("RAWA") && text(b).equals("RAWB"), "never resolve B to A or A to B");
        check(a.equals(SourceFiles.cached(dir,A,NAME,4,()->{throw new AssertionError("copied again");})), "reuse verified complete same URI");
        check(text(legacy).equals("legacy-not-attributable"), "do not adopt or change unverified unique-name legacy copies");
        File p = SourceFiles.cached(dir,"fixture:safe","../../look.dng",3,()->input("DNG"));
        check(p.getName().equals("look.dng") && p.getCanonicalPath().startsWith(dir.getCanonicalPath()+File.separator), "native path keeps extension and stays in the cache");
    }
    static void readFailures(File dir) throws Exception {
        int[] calls = {0};
        File f = SourceFiles.cached(dir,"fixture:retry",NAME,4,()->input(++calls[0] == 1 ? "RAF" : "RAW+"));
        check(calls[0]==2 && text(f).equals("RAW+"), "retry one short transfer; publish only complete data");
        File longCopy = SourceFiles.cached(dir,"fixture:underreported",NAME,2,()->input("RAW+"));
        check(text(longCopy).equals("RAW+"), "underreported lengths are not truncated");
        for (String tag : new String[]{"truncated", "empty", "refused", "stream-error"}) {
            try {
                SourceFiles.cached(dir,"fixture:"+tag,NAME,4,()->{
                    switch(tag) {
                        case "truncated": return input("AA");
                        case "empty": return input("");
                        case "refused": return null;
                        default: return new InputStream() {
                            private int reads;
                            @Override public int read() throws IOException {
                                if (++reads<5) return 'a';
                                throw new IOException("fixture reader error");
                            }
                        };
                    }
                });
                throw new AssertionError(tag+" accepted by copy");
            } catch (IOException expected) { checks++; }
        }
        try (var paths = Files.walk(dir.toPath())) {
            check(paths.noneMatch(p->p.getFileName().toString().endsWith(".part")), "no partial file is committed or left behind");
        }
    }
    static void atomicPublication(File dir) throws Exception {
        CountDownLatch paused = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicReference<Throwable> failed = new AtomicReference<>();
        AtomicReference<File> result = new AtomicReference<>();
        File first = SourceFiles.cached(dir,"fixture:slow",NAME,0,()->input("OLD"));
        Thread writer = new Thread(()->{
            try {
                result.set(SourceFiles.cached(dir,"fixture:slow",NAME,0,()->new InputStream(){
                    boolean sent;
                    @Override public int read() { throw new AssertionError("use bulk read"); }
                    @Override public int read(byte[] b,int off,int len) throws IOException {
                        if (!sent) { sent=true; System.arraycopy(bytes("NEW+"),0,b,off,4); return 4; }
                        paused.countDown();
                        try { if (!release.await(5,TimeUnit.SECONDS)) throw new IOException("timed out"); }
                        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
                        return -1;
                    }
                }));
            } catch (Throwable t) { failed.set(t); }
        });
        writer.start();
        try {
            check(paused.await(5,TimeUnit.SECONDS), "observed an in-flight copy");
            check(text(first).equals("OLD"), "readers do not see a truncated replacement");
        } finally { release.countDown(); writer.join(6000); }
        check(!writer.isAlive() && failed.get()==null && first.equals(result.get())
                && text(first).equals("NEW+"), "atomically publish final bytes");
    }

    public static void main(String[] args) throws Exception {
        final Path tmp = Files.createTempDirectory(Path.of("app/build/compat-tests"),"source-files-");
        try { identity(tmp.toFile()); readFailures(tmp.toFile()); atomicPublication(tmp.toFile()); }
        finally {
            try (var paths = Files.walk(tmp)) {
                final Path[] files=paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new);
                for(Path file:files) Files.delete(file);
            }
        }
        System.out.println("  SourceFilesTest: " + checks + " checks");
    }
}
