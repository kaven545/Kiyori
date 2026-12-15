import settingsScreen from "./ui/index.ui.js";

export function registerToolPkg(): boolean {
  ToolPkg.registerToolboxUiModule({
    id: "deepseek_web_search_settings",
    runtime: "compose_dsl",
    screen: settingsScreen,
    params: {},
    title: {
      zh: "DeepSeek 搜索",
      en: "DeepSeek Search",
    },
  });

  console.log("[deepseek_web_search] plugin registered");
  return true;
}
