package com.tetherolide.ui.icons;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Static catalog of the bundled SVG icon resources under {@code /icons}. */
public final class SvgIconCatalog {

    private static final String[] PATHS = {
        "icons/actions/action-01.svg",
        "icons/actions/action-02.svg",
        "icons/actions/action-03.svg",
        "icons/actions/action-04.svg",
        "icons/actions/action-05.svg",
        "icons/actions/action-06.svg",
        "icons/actions/action-07.svg",
        "icons/actions/action-08.svg",
        "icons/actions/action-09.svg",
        "icons/actions/action-10.svg",
        "icons/actions/action-11.svg",
        "icons/actions/action-12.svg",
        "icons/agent-tools/agent-tool-01.svg",
        "icons/agent-tools/agent-tool-02.svg",
        "icons/agent-tools/agent-tool-03.svg",
        "icons/agent-tools/agent-tool-04.svg",
        "icons/agent-tools/agent-tool-05.svg",
        "icons/agent-tools/agent-tool-06.svg",
        "icons/agent-tools/agent-tool-07.svg",
        "icons/agent-tools/agent-tool-08.svg",
        "icons/agent-tools/agent-tool-09.svg",
        "icons/agent-tools/agent-tool-10.svg",
        "icons/file-formats/format-01.svg",
        "icons/file-formats/format-02.svg",
        "icons/file-formats/format-03.svg",
        "icons/file-formats/format-04.svg",
        "icons/file-formats/format-05.svg",
        "icons/file-formats/format-06.svg",
        "icons/file-formats/format-07.svg",
        "icons/file-formats/format-08.svg",
        "icons/file-formats/format-09.svg",
        "icons/file-formats/format-10.svg",
        "icons/interface/agent.svg",
        "icons/interface/chat.svg",
        "icons/interface/edit.svg",
        "icons/interface/favicon.svg",
        "icons/interface/settings.svg",
        "icons/languages/language-01.svg",
        "icons/languages/language-02.svg",
        "icons/languages/language-03.svg",
        "icons/languages/language-04.svg",
        "icons/languages/language-05.svg",
        "icons/languages/language-06.svg",
        "icons/languages/language-07.svg",
        "icons/languages/language-08.svg",
        "icons/languages/language-09.svg",
        "icons/languages/language-10.svg",
        "icons/languages/language-11.svg",
        "icons/languages/language-12.svg",
        "icons/mcp-integrations/mcp-01.svg",
        "icons/mcp-integrations/mcp-02.svg",
        "icons/mcp-integrations/mcp-03.svg",
        "icons/mcp-integrations/mcp-04.svg",
        "icons/mcp-integrations/mcp-05.svg",
        "icons/mcp-integrations/mcp-06.svg",
        "icons/mcp-integrations/mcp-07.svg",
        "icons/mcp-integrations/mcp-08.svg",
        "icons/models/model-01.svg",
        "icons/models/model-02.svg",
        "icons/models/model-03.svg",
        "icons/models/model-04.svg",
        "icons/models/model-05.svg",
        "icons/models/model-06.svg",
        "icons/models/model-07.svg",
        "icons/models/model-08.svg",
        "icons/models/model-09.svg",
        "icons/models/model-10.svg",
        "icons/navigation/nav-01.svg",
        "icons/navigation/nav-02.svg",
        "icons/navigation/nav-03.svg",
        "icons/navigation/nav-04.svg",
        "icons/navigation/nav-05.svg",
        "icons/navigation/nav-06.svg",
        "icons/navigation/nav-07.svg",
        "icons/navigation/nav-08.svg",
        "icons/navigation/nav-09.svg",
        "icons/navigation/nav-10.svg",
        "icons/platforms/platform-01.svg",
        "icons/platforms/platform-02.svg",
        "icons/platforms/platform-03.svg",
        "icons/platforms/platform-04.svg",
        "icons/platforms/platform-05.svg",
        "icons/providers/provider-01.svg",
        "icons/providers/provider-02.svg",
        "icons/providers/provider-03.svg",
        "icons/providers/provider-04.svg",
        "icons/providers/provider-05.svg",
        "icons/providers/provider-06.svg",
        "icons/providers/provider-07.svg",
        "icons/providers/provider-08.svg",
        "icons/providers/provider-09.svg",
        "icons/providers/provider-10.svg",
        "icons/providers/provider-11.svg",
        "icons/providers/provider-12.svg",
        "icons/settings/setting-01.svg",
        "icons/settings/setting-02.svg",
        "icons/settings/setting-03.svg",
        "icons/settings/setting-04.svg",
        "icons/settings/setting-05.svg",
        "icons/settings/setting-06.svg",
        "icons/settings/setting-07.svg",
        "icons/settings/setting-08.svg",
        "icons/settings/setting-09.svg",
        "icons/settings/setting-10.svg",
        "icons/status/status-01.svg",
        "icons/status/status-02.svg",
        "icons/status/status-03.svg",
        "icons/status/status-04.svg",
        "icons/status/status-05.svg",
        "icons/status/status-06.svg",
        "icons/status/status-07.svg",
        "icons/status/status-08.svg",
        "icons/status/status-09.svg",
        "icons/status/status-10.svg",
        "icons/tools/tool-01.svg",
        "icons/tools/tool-02.svg",
        "icons/tools/tool-03.svg",
        "icons/tools/tool-04.svg",
        "icons/tools/tool-05.svg",
        "icons/tools/tool-06.svg",
        "icons/tools/tool-07.svg",
        "icons/tools/tool-08.svg",
        "icons/tools/tool-09.svg",
        "icons/tools/tool-10.svg",
    };

    private static final Map<String, String> BY_NAME = index();

    private SvgIconCatalog() {
    }

    /** Returns the classpath resource for a cataloged icon name, or null. */
    public static String resourceFor(String name) {
        if (name == null) {
            return null;
        }
        return BY_NAME.get(name);
    }

    public static boolean contains(String name) {
        return resourceFor(name) != null;
    }

    /** Every cataloged classpath resource, in stable order. */
    public static List<String> allPaths() {
        return Collections.unmodifiableList(new ArrayList<String>(BY_NAME.values()));
    }

    private static Map<String, String> index() {
        Map<String, String> map = new LinkedHashMap<String, String>();
        for (int i = 0; i < PATHS.length; i++) {
            String path = PATHS[i];
            int slash = path.lastIndexOf('/');
            String file = slash >= 0 ? path.substring(slash + 1) : path;
            String name = file.substring(0, file.length() - 4);
            if (!map.containsKey(name)) {
                map.put(name, path);
            }
        }
        return Collections.unmodifiableMap(map);
    }
}
