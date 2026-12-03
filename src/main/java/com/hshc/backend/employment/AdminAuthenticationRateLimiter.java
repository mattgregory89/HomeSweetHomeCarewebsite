package com.hshc.backend.employment;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class AdminAuthenticationRateLimiter {

    private static final long WINDOW_MILLIS = Duration.ofMinutes(1).toMillis();
    private static final int MAX_FAILURES_PER_WINDOW = 5;
    private static final int MAX_TRACKED_CLIENTS = 4096;

    private final Map<String, FailureWindow> failures = new LinkedHashMap<>(16, 0.75f, true);

    public synchronized boolean isAllowed(String clientAddress) {
        FailureWindow window = failures.get(clientAddress);
        if (window == null) {
            return true;
        }
        if (System.currentTimeMillis() - window.startedAtMillis >= WINDOW_MILLIS) {
            failures.remove(clientAddress);
            return true;
        }
        return window.count < MAX_FAILURES_PER_WINDOW;
    }

    public synchronized void recordFailure(String clientAddress) {
        long now = System.currentTimeMillis();
        FailureWindow window = failures.get(clientAddress);
        if (window == null || now - window.startedAtMillis >= WINDOW_MILLIS) {
            removeExpiredWindows(now);
            if (failures.size() >= MAX_TRACKED_CLIENTS) {
                Iterator<String> oldest = failures.keySet().iterator();
                if (oldest.hasNext()) {
                    oldest.next();
                    oldest.remove();
                }
            }
            failures.put(clientAddress, new FailureWindow(now, 1));
            return;
        }
        window.count++;
    }

    public synchronized void recordSuccess(String clientAddress) {
        failures.remove(clientAddress);
    }

    private void removeExpiredWindows(long now) {
        failures.entrySet().removeIf(entry ->
                now - entry.getValue().startedAtMillis >= WINDOW_MILLIS);
    }

    private static final class FailureWindow {
        private final long startedAtMillis;
        private int count;

        private FailureWindow(long startedAtMillis, int count) {
            this.startedAtMillis = startedAtMillis;
            this.count = count;
        }
    }
}
