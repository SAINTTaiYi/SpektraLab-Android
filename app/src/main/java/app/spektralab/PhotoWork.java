/*
 * SpektraLab Android - https://github.com/SAINTTaiYi/SpektraLab-Android
 * Copyright (C) 2026 SAINTTaiYi and contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package app.spektralab;

import java.util.ArrayList;
import java.util.List;

/** Editor-thread bookkeeping. Identities are objects, never strip positions. */
final class PhotoWork {
    private PhotoWork() { }

    // The user explicitly chose 3400; do not reinterpret it on an engine change.
    static int fotuBatchEdge(String tier, int deviceEdge) {
        if (!"preview".equals(tier)) return deviceEdge;
        return deviceEdge > 0 ? Math.min(3400, deviceEdge) : 3400;
    }

    /** One load at a time. A newer tap replaces the queued tap, not the running decode. */
    static final class Opens<T> {
        private volatile T active;
        private T queued;
        T active() { return active; }
        boolean submit(T request) {
            if (active != null) {
                queued = request;
                return false;
            }
            active = request;
            return true;
        }
        boolean owns(T request) { return request != null && request == active; }
        T complete(T request) {
            if (!owns(request)) return null;
            T next = queued;
            queued = null;
            active = next;
            return next;
        }
    }

    /** The paused/stopped queue still owns the in-flight open or write, through cleanup. */
    static final class Batch<T> {
        static final class Item<T> {
            final int number;
            final T value;
            Item(int number, T value) { this.number = number; this.value = value; }
        }
        private final List<T> plan;
        private int next;
        private Item<T> active;
        private int success, failed;
        private boolean stop;

        Batch(List<T> plan) { this.plan = new ArrayList<>(plan); }
        int total() { return plan.size(); }
        int success() { return success; }
        int failed() { return failed; }
        int remaining() { return plan.size() - next; }
        boolean stopping() { return stop; }
        void stop() { stop = true; }
        boolean owns(Item<T> item) { return item != null && active == item; }
        boolean readyToFinish() { return active == null && (stop || next == plan.size()); }
        Item<T> take() {
            if (stop || active != null || next == plan.size()) return null;
            return active = new Item<>(next + 1, plan.get(next++));
        }
        boolean complete(Item<T> item, boolean wroteFile) {
            if (!owns(item)) return false;
            active = null;
            if (wroteFile) ++success; else ++failed;
            return true;
        }
        // Stop during decode: the item never went to the writer. Count it with
        // the other unprocessed items rather than as a failed or saved photo.
        boolean stopBeforeWrite(Item<T> item) {
            if (!stop || !owns(item)) return false;
            active = null;
            --next;
            return true;
        }
    }
}
