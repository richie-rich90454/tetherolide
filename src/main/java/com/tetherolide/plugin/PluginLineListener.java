package com.tetherolide.plugin;

/** Named callback for one complete line of plugin output. */
interface PluginLineListener {

    void onLine(String line);
}
