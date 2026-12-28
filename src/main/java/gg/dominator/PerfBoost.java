package gg.dominator;

import net.minecraft.client.MinecraftClient;

public final class PerfBoost {
    private static long lastFrameNs = 0L;
    private static double smoothedFrameMs = 8.0;
    private static int savedMaxFps = -1;
    private static boolean wasUnfocused = false;
    private static int tickCount = 0;

    private PerfBoost() {}

    /**
     * Called once per rendered frame to track real frame pacing without allocating objects.
     */
    public static void onFrame() {
        long now = System.nanoTime();
        if (lastFrameNs != 0L) {
            double dtMs = (now - lastFrameNs) * 1e-6;
            if (dtMs > 0.1 && dtMs < 500.0) {
                smoothedFrameMs = smoothedFrameMs * 0.90 + dtMs * 0.10;
            }
        }
        lastFrameNs = now;
    }

    /**
     * Called every client tick to manage unfocused FPS throttling and adaptive scan budgets.
     */
    public static void onTick(MinecraftClient client) {
        if (client == null || client.options == null) return;
        tickCount++;

        if (!DominatorConfig.perfBoostEnabled) {
            restoreFps(client);
            return;
        }

        // 1. Unfocused FPS limiter (saves GPU/CPU when tabbed out, restores instantly on focus)
        if (DominatorConfig.unfocusedFpsLimit) {
            boolean focused = client.isWindowFocused();
            if (!focused) {
                int current = client.options.getMaxFps().getValue();
                if (!wasUnfocused && current > 15) {
                    savedMaxFps = current;
                    client.options.getMaxFps().setValue(15);
                }
                wasUnfocused = true;
            } else if (wasUnfocused) {
                restoreFps(client);
            }
        } else if (wasUnfocused) {
            restoreFps(client);
        }

        // 2. Periodically clear cached item tag strings so memory never bloats
        if (tickCount % 600 == 0) {
            ItemTags.clearLabelCache();
        }
    }

    private static void restoreFps(MinecraftClient client) {
        if (wasUnfocused && savedMaxFps > 0 && client.options != null) {
            client.options.getMaxFps().setValue(savedMaxFps);
        }
        savedMaxFps = -1;
        wasUnfocused = false;
    }

    /**
     * Returns how many chunks Scan.java is allowed to process this tick based on current FPS.
     */
    public static int scanBudget() {
        if (!DominatorConfig.perfBoostEnabled) return 3;
        if (smoothedFrameMs > 22.0) return (tickCount % 2 == 0) ? 1 : 0; // < 45 FPS: scan 0.5 chunks/tick
        if (smoothedFrameMs > 15.0) return 1;                             // < 66 FPS: scan 1 chunk/tick
        return 2;                                                         // Smooth: scan 2 chunks/tick
    }

    public static double fpsEstimate() {
        return smoothedFrameMs > 0.1 ? Math.min(999.0, 1000.0 / smoothedFrameMs) : 60.0;
    }
}
