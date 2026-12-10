package com.lumina.twinstar.algorithm.execution;

/**
 * Numbers of the execution the mod around the engine sets (the engine has no config of its own): how often a GUI machine is looked
 * into and how long the tool waits. The defaults are what the engine does without any.
 */
public final class ExecutionSettings {
    private static volatile long guiPollTicks = 1, toolDelayTicks = 1;
    private static volatile long forcedIdleSeconds = 30 * 60;
    private static volatile int maxForcedJobs = 4;
    private static volatile boolean cpuReport = true;
    private static volatile boolean realCrafting;

    private ExecutionSettings() {
    }

    public static void set(long guiPollTicks, long toolDelayTicks) {
        ExecutionSettings.guiPollTicks = Math.max(1, guiPollTicks);
        ExecutionSettings.toolDelayTicks = Math.max(0, toolDelayTicks);
    }

    /** Forced orders: how long one that lacks materials may make no progress before it is cancelled, and how many may wait at once. */
    public static void setForced(long idleSeconds, int maxJobs) {
        forcedIdleSeconds = Math.max(10, idleSeconds);
        maxForcedJobs = Math.max(1, maxJobs);
    }

    /** Whether the server measures and sends the memory and speed panel of the crafting status screens. */
    public static void setCpuReport(boolean on) {
        cpuReport = on;
    }

    /** Whether crafting patterns the hub finishes itself run their real recipe (what the recipe makes and leaves behind). */
    public static void setRealCrafting(boolean on) {
        realCrafting = on;
    }

    public static boolean realCrafting() {
        return realCrafting;
    }

    public static boolean cpuReport() {
        return cpuReport;
    }

    public static long forcedIdleNanos() {
        return forcedIdleSeconds * 1_000_000_000L;
    }

    public static int maxForcedJobs() {
        return maxForcedJobs;
    }

    /** How often (ticks) a machine without item slots has its GUI opened to see whether a product is in it. */
    static long guiPollTicks() {
        return guiPollTicks;
    }

    /** How long (ticks) the machine is left alone between its last material and the tool right-click. */
    static long toolDelayTicks() {
        return toolDelayTicks;
    }
}
