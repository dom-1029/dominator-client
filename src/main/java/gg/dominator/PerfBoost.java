package gg.dominator;

import net.minecraft.client.MinecraftClient;

public final class PerfBoost {
    private static long lastFrameNs = 0L;
    private static double smoothedFrameMs = 8.0;
    private static int tickCount = 0;

    private PerfBoost() {}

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

    public static void onTick(MinecraftClient client) {
        if (client == null || client.options == null) return;
        tickCount++;

        // Rescue maxFps if an earlier run permanently saved 10 or 15 into options.txt
        int currentMaxFps = client.options.getMaxFps().getValue();
        if (currentMaxFps <= 20) {
            client.options.getMaxFps().setValue(120);
        }

        // Periodically clear cached item tag strings so memory never bloats
        if (tickCount % 600 == 0) {
            ItemTags.clearLabelCache();
        }
    }

    public static int scanBudget() {
        if (!DominatorConfig.perfBoostEnabled) return 1;
        if (smoothedFrameMs > 22.0) return (tickCount % 3 == 0) ? 1 : 0;
        return 1;
    }

    public static double fpsEstimate() {
        return smoothedFrameMs > 0.1 ? Math.min(999.0, 1000.0 / smoothedFrameMs) : 60.0;
    }
}
