/* METADATA
{
  "name": "deepseek_web_search",
  "version": "1.0.0",
  "api_version": "1.0.0",
  "display_name": {
    "zh": "DeepSeek 搜索",
    "en": "DeepSeek Search"
  },
  "description": {
    "zh": "需要网页检索结果时调用 DeepSeek 官方 Search API；返回结构化搜索结果列表（标题、链接、摘要、来源信息），由主模型据此作答。",
    "en": "Use the official DeepSeek Search API when web search results are needed; returns structured search results (titles, links, summaries, source metadata) for the primary model to answer from."
  },
  "enabledByDefault": true,
  "category": "Search",
  "tools": [
    {
      "name": "deepseek_search",
      "description": {
        "zh": "需要最新网页资料时调用 DeepSeek 搜索；返回结构化搜索结果列表，包含标题、链接、摘要、站点、日期与权威度，不生成最终回答。",
        "en": "Use DeepSeek Search for current web results; returns structured search results with titles, links, snippets, summaries, site metadata, dates, and authority. It does not generate the final answer."
      },
      "parameters": [
        {
          "name": "query",
          "description": {
            "zh": "搜索词，1 到 10000 个 Unicode 字符；支持 site:、-site:、引号、lang:、after:、before: 等搜索语法。",
            "en": "Search query, 1 to 10000 Unicode characters; supports site:, -site:, quoted phrases, lang:, after:, and before:."
          },
          "type": "string",
          "required": true
        },
        {
          "name": "count",
          "description": {
            "zh": "可选返回结果条数，1 到 50；省略时使用插件配置的默认值。",
            "en": "Optional number of results, from 1 to 50; omit to use the plugin-configured default."
          },
          "type": "number",
          "required": false
        },
        {
          "name": "need_content",
          "description": {
            "zh": "可选，是否在结果中返回网页正文；省略时使用插件配置的默认值。",
            "en": "Optional whether to include full page content in results; omit to use the plugin-configured default."
          },
          "type": "boolean",
          "required": false
        },
        {
          "name": "ori_question",
          "description": {
            "zh": "可选的用户原始问题，1 到 128 个 Unicode 字符，用于帮助理解检索意图。",
            "en": "Optional original user question, 1 to 128 Unicode characters, used to better understand search intent."
          },
          "type": "string",
          "required": false
        },
        {
          "name": "localization",
          "description": {
            "zh": "可选的 IP 地址字符串，用于按地区本地化搜索结果。",
            "en": "Optional IP address string used to localize search results."
          },
          "type": "string",
          "required": false
        }
      ]
    }
  ]
}
*/

type SearchToolParams = {
  query: string;
  count?: number;
  need_content?: boolean;
  ori_question?: string;
  localization?: string;
};

export async function deepseek_search(
  params: SearchToolParams
): Promise<ToolPkg.DeepSeekWebSearchResult> {
  const request: ToolPkg.DeepSeekWebSearchRequest = {
    query: params.query,
  };
  if (params.count !== undefined) {
    request.count = params.count;
  }
  if (params.need_content !== undefined) {
    request.need_content = params.need_content;
  }
  if (params.ori_question !== undefined) {
    request.ori_question = params.ori_question;
  }
  if (params.localization !== undefined) {
    request.localization = params.localization;
  }
  return ToolPkg.services.deepSeekWebSearch.search(request);
}
