(() => {
  "use strict";
  if (window.__IBRAHIM_SCRIPT_LOADER__) return;
  window.__IBRAHIM_SCRIPT_LOADER__ = true;

  const inject = (name, code) => {
    try {
      const pageWindow = window.wrappedJSObject || window;
      if (pageWindow !== window && typeof pageWindow.eval === "function") {
        pageWindow.eval("(function(){\\n" + code + "\\n}).call(window);");
        return;
      }
    } catch (error) {
      console.warn("[Ibrahim Scripts] page-world eval failed", name, error);
    }

    try {
      const script = document.createElement("script");
      script.textContent = code + "\\n//# sourceURL=ibrahim-userscript-" + String(name).replace(/[^a-z0-9_.-]/gi, "_") + ".js";
      (document.documentElement || document.head || document).appendChild(script);
      script.remove();
    } catch (error) {
      console.error("[Ibrahim Scripts] injection failed", name, error);
    }
  };

  browser.runtime.sendMessage({
    type: "ibrahim:get-scripts",
    url: location.href
  }).then(result => {
    const scripts = result && Array.isArray(result.scripts) ? result.scripts : [];
    for (const item of scripts) {
      if (item && typeof item.code === "string") inject(item.name || "script", item.code);
    }
  }).catch(error => console.error("[Ibrahim Scripts] native bridge error", error));
})();
