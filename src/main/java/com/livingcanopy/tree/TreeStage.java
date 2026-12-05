package com.livingcanopy.tree;

/** Stage thresholds are fractions of the tree's (jittered, config-scaled) lifespan. */
public enum TreeStage {
    SAPLING(0.00), YOUNG(0.08), MATURE(0.22), ANCIENT(0.60),
    DYING(1.00), SNAG(1.12), FALLEN(1.40);

    /** Width (in lifespan fractions) of the fallen-log decay phase. */
    public static final double FALLEN_SPAN = 0.30;
    public static final double DYING_SPAN = 0.12;

    public final double start;
    TreeStage(double start) { this.start = start; }

    public static TreeStage at(double fraction) {
        TreeStage r = SAPLING;
        for (TreeStage s : values()) if (fraction >= s.start) r = s;
        return r;
    }
    public boolean living() { return ordinal() <= DYING.ordinal(); }
    public boolean disperses() { return this == MATURE || this == ANCIENT; }
    public TreeStage next() { return values()[Math.min(ordinal() + 1, values().length - 1)]; }
}
