package com.tetherolide.ui.shell;

import com.tetherolide.ui.palette.PaletteActions;
import com.tetherolide.ui.palette.PaletteEntry;
import java.util.ArrayList;
import java.util.List;

/** Palette entries and activation for the shell's workspaces and commands. */
final class ShellPaletteActions implements PaletteActions {

    private final MainShell shell;

    ShellPaletteActions(MainShell shellValue) {
        this.shell = shellValue;
    }

    public List<PaletteEntry> staticEntries() {
        ArrayList<PaletteEntry> entries = new ArrayList<PaletteEntry>();
        String[] names = shell.workspaceNames();
        for (int index = 0; index < names.length; index++) {
            entries.add(new PaletteEntry(PaletteEntry.WORKSPACE,
                MainShell.displayName(names[index]), "Workspace", names[index]));
        }
        entries.add(new PaletteEntry(PaletteEntry.COMMAND, "New chat",
            "Command", "new-chat"));
        entries.add(new PaletteEntry(PaletteEntry.COMMAND, "Toggle theme",
            "Command", "toggle-theme"));
        entries.add(new PaletteEntry(PaletteEntry.COMMAND, "Refresh current view",
            "Command", "refresh-view"));
        entries.add(new PaletteEntry(PaletteEntry.COMMAND, "Open settings",
            "Command", "open-settings"));
        entries.add(new PaletteEntry(PaletteEntry.COMMAND, MainShell.CHECK_UPDATES_LABEL,
            "Command", "check-updates"));
        return entries;
    }

    public void activate(PaletteEntry entry) {
        if (entry == null) {
            return;
        }
        if (PaletteEntry.WORKSPACE.equals(entry.getKind())) {
            shell.show(entry.getTarget());
        } else if (PaletteEntry.CONVERSATION.equals(entry.getKind())) {
            shell.show("Chat");
        } else if (PaletteEntry.KNOWLEDGE.equals(entry.getKind())) {
            shell.show("Library");
        } else if (PaletteEntry.COMMAND.equals(entry.getKind())) {
            shell.runCommand(entry.getTarget());
        }
    }
}
