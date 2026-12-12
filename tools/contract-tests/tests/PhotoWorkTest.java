/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PhotoWorkTest {
    private static int assertions;
    private static void check(boolean ok, String message) {
        ++assertions;
        if (!ok) throw new AssertionError(message);
    }
    private static final class Frame {
        final String uri;
        final int savedLook;
        Frame(String uri, int savedLook) { this.uri = uri; this.savedLook = savedLook; }
    }

    private static void rapidSelection() {
        List<Frame> strip = new ArrayList<>();
        for (int i = 0; i < 120; i++) strip.add(new Frame("photo/"+i, i));
        Frame first = strip.get(119), second = strip.get(5), last = strip.get(53);
        PhotoWork.Opens<Frame> opens = new PhotoWork.Opens<>();
        check(opens.submit(first), "single accepted decode");
        check(!opens.submit(second), "do not start second decode in parallel");
        check(!opens.submit(last), "replace queued tap");
        check(opens.active() == first && !opens.owns(last), "running import remains its owner while it drains");
        check(opens.complete(second) == null && opens.active() == first, "late/foreign result cannot unlock running decode");
        strip.remove(0);
        check(opens.complete(first) == last && opens.active() == last && strip.indexOf(last) == 52,
                "last tapped identity survives moving positions");
        check(opens.complete(first) == null && opens.active() == last, "duplicate A result never opens/finalizes C");
        check(opens.complete(last) == null && opens.active() == null && strip.size() == 119,
                "reopening cannot append phantom chips");
    }

    private static void batchMixed() {
        // Two chips can be separate edits of a single file. A URI is not an item receipt.
        Frame a = new Frame("same.jpg", 11), b = new Frame("same.jpg", 22), c = new Frame("raw.nef", 33);
        List<Frame> editor = new ArrayList<>(List.of(a,b,c));
        PhotoWork.Batch<Frame> q = new PhotoWork.Batch<>(editor);
        Collections.reverse(editor);
        var first = q.take();
        check(first.number == 1 && first.value == a && first.value.savedLook == 11, "immutable start order and A settings");
        // Repeated ticks model arbitrarily long decoding; no timeout guesses readiness from a shared session.
        for (int i=0; i<1000; i++) check(q.take()==null && !q.readyToFinish(), "slow open doesn't advance the batch");
        check(q.complete(first,true), "published A");
        var second=q.take();
        check(second.value == b && second.value.savedLook == 22, "B keeps own edit despite same URI");
        check(!q.complete(first,false), "stale write receipt doesn't close B");
        check(q.complete(second,false), "B failed");
        var third=q.take();
        check(third.value == c && q.complete(third,true), "continue after B fails");
        check(q.readyToFinish() && q.success()==2 && q.failed()==1 && q.remaining()==0, "settled counts");
    }

    private static void cancellation() {
        for (boolean inWriter : new boolean[]{false,true}) {
            PhotoWork.Batch<String> q = new PhotoWork.Batch<>(List.of("A","B","C"));
            var a=q.take();
            check(q.complete(a,true), "A published");
            var b=q.take();
            q.stop();
            check(!q.readyToFinish() && q.take()==null && q.owns(b), "stop must not tear down an in-flight source");
            check(inWriter ? q.complete(b,true) : q.stopBeforeWrite(b), "drain the stopped item");
            check(q.readyToFinish() && q.failed()==0 && q.success()==(inWriter?2:1)
                    && q.remaining()==(inWriter?1:2), "never count an unread/waiting item as failed");
            check(!q.complete(b,false), "stale receipt after stop ignored");
        }
    }

    public static void main(String[] args) {
        rapidSelection(); batchMixed(); cancellation();
        check(PhotoWork.fotuBatchEdge("preview", 0)==3400, "requested Fotu preview cannot silently become full-size");
        check(PhotoWork.fotuBatchEdge("preview", 2048)==2048, "existing device limit on preview preserved");
        check(PhotoWork.fotuBatchEdge("full", 0)==0, "do not add a full-size export limit");
        System.out.println("  PhotoWorkTest: " + assertions + " checks (120-photo strip, late callbacks, slow open, distinct settings, partial failure and stop)");
    }
}
