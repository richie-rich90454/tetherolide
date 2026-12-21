package com.tetherolide.ui.interaction;

/** A scene-graph condition evaluated on the FX thread. */
interface FxCondition {
    boolean holds();
}
