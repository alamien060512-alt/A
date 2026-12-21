package dev.adaptiveres.core;

/** Which part of the frame is currently limiting the frame rate. */
public enum Limiter {
    /** GPU frame time is the long pole: lowering resolution will raise FPS. */
    GPU("GPU"),
    /** CPU work (ticking, chunk meshing, entity extraction...) is the long pole: lowering resolution would not help. */
    CPU("CPU"),
    /** CPU and GPU take about the same time. */
    BALANCED("CPU≈GPU"),
    /** No GPU timing available (timestamp queries unsupported or not yet measured). */
    UNKNOWN("?");

    private final String label;

    Limiter(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
