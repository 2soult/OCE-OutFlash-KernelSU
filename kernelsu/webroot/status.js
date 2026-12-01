"use strict";

const command = "sh /data/adb/modules/oce_outflash_cos17/status.sh";
const states = new Map([
  ["supported", "支持"],
  ["unsupported", "不支持"],
  ["missing", "未安装"],
  ["error", "检测失败"],
]);
const refresh = document.querySelector("#refresh");
const results = document.querySelector("#results");
const announcement = document.querySelector("#announcement");
const error = document.querySelector("#error");
const apps = Array.from(results.querySelectorAll("[data-app]"));
let requestId = 0;

function readStatus() {
  return new Promise((resolve, reject) => {
    if (!window.ksu || typeof window.ksu.exec !== "function") {
      reject(new Error("KernelSU bridge unavailable"));
      return;
    }

    const callback = `oceVersionStatus_${Date.now()}_${++requestId}`;
    const timeout = window.setTimeout(() => {
      delete window[callback];
      reject(new Error("Status query timed out"));
    }, 12000);

    window[callback] = (errno, stdout) => {
      window.clearTimeout(timeout);
      delete window[callback];
      if (errno === 0 && typeof stdout === "string") {
        resolve(stdout);
      } else {
        reject(new Error("Status query failed"));
      }
    };

    try {
      window.ksu.exec(command, "{}", callback);
    } catch (exception) {
      window.clearTimeout(timeout);
      delete window[callback];
      reject(exception);
    }
  });
}

function parseStatus(stdout) {
  const parsed = new Map();
  for (const line of stdout.split(/\r?\n/)) {
    const first = line.indexOf("|");
    const last = line.lastIndexOf("|");
    const state = line.slice(last + 1);
    if (first > 0 && last > first && states.has(state)) {
      const app = line.slice(0, first);
      const version = line.slice(first + 1, last);
      parsed.set(app, { version, state });
    }
  }
  return parsed;
}

async function updateStatus() {
  refresh.disabled = true;
  results.setAttribute("aria-busy", "true");
  announcement.textContent = "正在检测已安装版本。";
  error.hidden = true;

  let parsed;
  try {
    parsed = parseStatus(await readStatus());
  } catch {
    parsed = new Map();
    error.textContent = "无法读取版本。请在 KernelSU 管理器的模块页面打开后重试。";
    error.hidden = false;
  }

  const messages = [];
  for (const app of apps) {
    const { version, state } = parsed.get(app.dataset.app) || { version: "", state: "error" };
    const badge = app.querySelector(".badge");
    badge.dataset.state = state;
    badge.textContent = states.get(state);
    app.querySelector("[data-version]").textContent = version || "—";
    messages.push([app.querySelector("h2").textContent, version, badge.textContent].filter(Boolean).join("，"));
  }

  results.setAttribute("aria-busy", "false");
  refresh.disabled = false;
  announcement.textContent = `${messages.join("。 ")}。`;
}

refresh.addEventListener("click", updateStatus);
updateStatus();
