"use strict";

(() => {
  const profiles = new Set(["3018539", "4162079", "481895"]);
  const profileOrigin = "https://www.coolapk.com/u/";
  const appProfileOrigin = "coolmarket://www.coolapk.com/u/";
  const viewActivity = "/system/bin/am start --user current -a android.intent.action.VIEW";
  const launchError = document.querySelector("#contributor-error");
  let pending = false;
  let launchId = 0;

  function startActivity(command) {
    return new Promise((resolve) => {
      const callback = "oceCoolapkLaunch_" + Date.now() + "_" + ++launchId;
      const timeout = window.setTimeout(() => complete(false), 6000);

      function complete(success) {
        window.clearTimeout(timeout);
        delete window[callback];
        resolve(success);
      }

      window[callback] = (code, stdout, stderr) => {
        const output = [stdout, stderr].join("\n");
        complete(code === 0 && !/^Error(?:\s|:)|^Warning: Activity not started because/m.test(output));
      };

      try {
        window.ksu.exec(command, "{}", callback);
      } catch {
        complete(false);
      }
    });
  }

  for (const link of document.querySelectorAll("[data-coolapk]")) {
    link.addEventListener("click", async (event) => {
      const profile = link.dataset.coolapk;
      const hasShell = typeof window.ksu?.exec === "function";
      const hasExternal = typeof window.ksu_download?.openExternal === "function";
      if (!profiles.has(profile) || (!hasShell && !hasExternal)) return;

      event.preventDefault();
      if (pending) return;
      pending = true;
      link.setAttribute("aria-busy", "true");
      launchError.hidden = true;
      try {
        const https = profileOrigin + profile;
        const deepLink = appProfileOrigin + profile;
        // The managers' external bridge accepts only HTTP(S). The app intent uses a fixed profile ID.
        const opened = hasShell && await startActivity(
          viewActivity + " -d " + deepLink + " -p com.coolapk.market",
        );
        if (!opened) {
          if (hasExternal) {
            window.ksu_download.openExternal(https);
          } else {
            launchError.hidden = await startActivity(viewActivity + " -d " + https);
          }
        }
      } catch {
        launchError.hidden = false;
      } finally {
        pending = false;
        link.removeAttribute("aria-busy");
      }
    });
  }
})();
