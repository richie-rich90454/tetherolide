package com.tetherolide.ui.palette;

import java.util.List;

/** Host-supplied entries and activation for the command palette. */
public interface PaletteActions {

    /** Workspace and command rows that do not need a database read. */
    List<PaletteEntry> staticEntries();

    /** Runs the row's target; the palette closes afterwards. */
    void activate(PaletteEntry entry);
}
