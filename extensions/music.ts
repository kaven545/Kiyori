/* METADATA
{
    "name": "music",
    "api_version": "1.0.0",
    "display_name": {
        "zh": "内置音乐助手",
        "en": "Kiyori Music"
    },
    "description": {
        "zh": "调用 Kiyori 内置音乐播放器：搜索歌曲、播放与管理队列、读取歌词、收藏/历史/列表和状态。首次阅读 help；复用用户音源，不需要向 AI 提供密钥。",
        "en": "Search, play, queue and read lyrics through Kiyori’s shared music player. Read help first. Uses the configured source without exposing credentials."
    },
    "enabledByDefault": true,
    "category": "Media",
    "tools": [
        {
            "name": "help",
            "description": {
                "zh": "开始使用音乐能力前阅读流程、状态和错误恢复说明。",
                "en": "Read the workflow, playback states and error recovery before using music tools."
            },
            "parameters": []
        },
        {
            "name": "capabilities",
            "description": {
                "zh": "读取已启用音源的平台/音质能力与当前音质；不返回私有音源链接，不修改配置。",
                "en": "Read enabled source platforms, quality capabilities and selected quality without exposing private source URLs or changing settings."
            },
            "parameters": []
        },
        {
            "name": "search",
            "description": {
                "zh": "按歌名、歌手或专辑搜索歌曲。返回 track_ref；核对歌手/专辑/版本后再播放，不自动选择首项。搜索不会改变用户的搜索页面；遵循原搜索历史偏好。",
                "en": "Search by song, artist or album. Returns track_ref; verify artist, album and version before playback. Does not select the first match or change the search page; follows existing history preferences."
            },
            "parameters": [
                {
                    "name": "query",
                    "description": {
                        "zh": "1..200 字符关键词",
                        "en": "Keyword with 1..200 characters."
                    },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "platform",
                    "description": {
                        "zh": "wy 网易云(默认)/tx QQ/kg 酷狗/kw 酷我/mg 咪咕",
                        "en": "wy NetEase (default), tx QQ, kg Kugou, kw Kuwo or mg Migu."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "page",
                    "description": {
                        "zh": "1..1000 页，后续页使用 next_page",
                        "en": "Page 1..1000; continue using next_page."
                    },
                    "type": "number",
                    "required": false
                }
            ]
        },
        {
            "name": "library",
            "description": {
                "zh": "读取收藏、播放历史、自建列表或列表歌曲。不修改曲库；本地歌曲若已在列表/队列中也可取得引用。",
                "en": "Read favorites, playback history, user lists or list tracks without changing the library. Local tracks already in a list or queue can also provide references."
            },
            "parameters": [
                {
                    "name": "collection",
                    "description": {
                        "zh": "favorites(默认)/history/playlists/playlist",
                        "en": "favorites (default), history, playlists or playlist."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "list_id",
                    "description": {
                        "zh": "collection=playlist 时必填，使用 playlists 返回的 ID",
                        "en": "Required for collection=playlist; use an ID returned by playlists."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "offset",
                    "description": {
                        "zh": "从 0 开始，续页使用 next_offset",
                        "en": "Zero-based offset; continue using next_offset."
                    },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "limit",
                    "description": {
                        "zh": "1..50，默认 20",
                        "en": "1..50 entries, default 20."
                    },
                    "type": "number",
                    "required": false
                }
            ]
        },
        {
            "name": "play",
            "description": {
                "zh": "用已返回的 track_ref 替换音乐队列并开始播放；只在用户要求播放时调用。接受不代表出声，随后查询 status，不重试 play 来轮询。不改变音源、音质、模式和音量。",
                "en": "Replace the music queue with returned track_refs and start only when requested. Acceptance does not mean audible playback; query status instead of repeating play. Keeps source, quality, repeat and volume settings."
            },
            "parameters": [
                {
                    "name": "track_refs",
                    "description": {
                        "zh": "1..50 个 track_ref 的数组；不可编造歌曲身份",
                        "en": "1..50 track_ref values returned by a query; do not invent track identities."
                    },
                    "type": "array",
                    "required": true
                },
                {
                    "name": "start_index",
                    "description": {
                        "zh": "起播下标，从 0 开始",
                        "en": "Zero-based index of the first track to play."
                    },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "expected_entry_id",
                    "description": {
                        "zh": "可选，要求当前曲目仍为此 entry_id，否则失败",
                        "en": "Optional current entry identity check; provide for commands based on observed playback state."
                    },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "enqueue",
            "description": {
                "zh": "把歌曲引用追加队列；next=true 插到当前曲目之后。仅加入队列，不自动播放；空队列可用 control resume 开始。",
                "en": "Append track references; next=true inserts after the current entry. Does not start playback automatically; use control resume for an empty queue."
            },
            "parameters": [
                {
                    "name": "track_refs",
                    "description": {
                        "zh": "1..50 个查询返回的 track_ref",
                        "en": "1..50 track_ref values returned by a query; do not invent track identities."
                    },
                    "type": "array",
                    "required": true
                },
                {
                    "name": "next",
                    "description": {
                        "zh": "是否下一首播放，默认 false",
                        "en": "Insert after the current entry, default false."
                    },
                    "type": "boolean",
                    "required": false
                },
                {
                    "name": "expected_entry_id",
                    "description": {
                        "zh": "可选当前条目身份校验",
                        "en": "Optional current entry identity check; provide for commands based on observed playback state."
                    },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "lyrics",
            "description": {
                "zh": "读取歌曲原文或翻译歌词，不需要先播放。首次用 track_ref 或省略以读取当前歌曲；返回歌词快照 lyric_ref。续页只传 lyric_ref 和 next_offset，可完整取回长歌词，切歌不影响快照。",
                "en": "Read original or translated lyrics without starting playback. Start with track_ref or the current song; continue using the returned lyric_ref and next_offset. The snapshot remains unchanged when the song changes."
            },
            "parameters": [
                {
                    "name": "track_ref",
                    "description": {
                        "zh": "首次读取的歌曲引用，与 lyric_ref 互斥",
                        "en": "Initial track reference; mutually exclusive with lyric_ref."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "lyric_ref",
                    "description": {
                        "zh": "已返回的歌词快照，5 分钟内有效；续页必须传",
                        "en": "Returned lyrics snapshot, valid for 5 minutes; required when continuing."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "kind",
                    "description": {
                        "zh": "original(默认)/translation；不生成缺失翻译",
                        "en": "original (default) or translation; does not create missing translations."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "offset",
                    "description": {
                        "zh": "默认 0；续页使用 next_offset",
                        "en": "Default 0; continue using next_offset."
                    },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "limit",
                    "description": {
                        "zh": "256..8000 字符，默认 4000",
                        "en": "256..8000 characters, default 4000."
                    },
                    "type": "number",
                    "required": false
                }
            ]
        },
        {
            "name": "status",
            "description": {
                "zh": "读取唯一播放器当前事实。resolving/buffering 不代表已出声；error 明确失败；suspended 表示运行时未被音乐占用。不要重复 play 轮询。",
                "en": "Read facts from the shared player. Resolving/buffering does not prove audible playback; error indicates failure and suspended means music does not own playback. Do not poll by repeating play."
            },
            "parameters": []
        },
        {
            "name": "queue",
            "description": {
                "zh": "分页读取音乐队列与当前状态。entry_id 区分重复歌曲；select/remove 使用该 ID，不使用易变的数组下标。",
                "en": "Read a page of queue entries and current state. entry_id distinguishes duplicates; use it for select/remove rather than a changing array index."
            },
            "parameters": [
                {
                    "name": "offset",
                    "description": {
                        "zh": "从 0 开始，续页使用 next_offset",
                        "en": "Zero-based offset; continue using next_offset."
                    },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "limit",
                    "description": {
                        "zh": "1..50，默认 20",
                        "en": "1..50 entries, default 20."
                    },
                    "type": "number",
                    "required": false
                }
            ]
        },
        {
            "name": "control",
            "description": {
                "zh": "控制当前音乐。pause/resume/stop/next/previous/select/remove/seek/volume/repeat；暂停或停止不操作视频。恢复/选曲/切歌可显式抢回音乐运行时。",
                "en": "Control music with pause/resume/stop/next/previous/select/remove/seek/volume/repeat. Pause/stop does not affect video. Resume, select or track changes explicitly reclaim playback for music."
            },
            "parameters": [
                {
                    "name": "command",
                    "description": {
                        "zh": "控制命令",
                        "en": "Music control command."
                    },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "entry_id",
                    "description": {
                        "zh": "select/remove 必填，来自 queue",
                        "en": "Required for select/remove; use an ID returned by queue."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "expected_entry_id",
                    "description": {
                        "zh": "可选；seek/next 等根据旧状态决策时建议提供",
                        "en": "Optional current entry identity check; provide for commands based on observed playback state."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "position_ms",
                    "description": {
                        "zh": "seek 必填，非负整数，不能超过时长",
                        "en": "Required for seek; nonnegative integer not exceeding the duration."
                    },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "volume",
                    "description": {
                        "zh": "volume 必填，0..1 有限数字",
                        "en": "Required for volume; finite number from 0 to 1."
                    },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "repeat",
                    "description": {
                        "zh": "repeat 必填：off 顺序/one 单曲循环/all 列表循环/shuffle 随机/single 单曲一次",
                        "en": "Required for repeat: off sequential, one repeat one, all repeat list, shuffle random, single play once."
                    },
                    "type": "string",
                    "required": false
                }
            ]
        }
    ]
}
*/

import type { MusicRequestInputs } from './types/music';

const MUSIC_HELP = {
    workflow: ['capabilities 检查当前音源和音质', 'search 或 library 查询歌曲，核对版本，使用 track_ref',
        '用户要求播放时调用 play；仅排队调用 enqueue', 'status 确认当前状态；resolving/buffering 时稍后再查，不能重复 play',
        'lyrics 直接读取，不必播放；按 lyric_ref + next_offset 续页直到 complete=true'],
    references: 'track_ref 最多保留 256 首、30 分钟，应用进程退出即失效；失效重新查询。entry_id 属于队列条目，可区分同一歌的重复项。',
    lyrics: '歌词快照最多 8 份、总计 2 Mi 字符、5 分钟。原文/翻译分别分页，使用 UTF-16 字符偏移 next_offset，不自行计算偏移。available=false 表示平台没有提供，不应编造。',
    errors: { STALE_TRACK_REF: '重新搜索或读 library/queue', STALE_LYRIC_REF: '从 track_ref 和 offset=0 重新获取',
        CURRENT_TRACK_CHANGED: '重新读取 status 后决定操作', STALE_QUEUE_ENTRY: '重新读取 queue',
        SOURCE_REQUIRED: '用户在音乐设置导入并启用 LX 音源', PLATFORM_UNSUPPORTED: '查看 capabilities，由用户明确决定平台或音源',
        QUALITY_UNSUPPORTED: '在音乐设置选择当前音源支持的音质', SEEK_UNAVAILABLE: '等待就绪或显式恢复音乐',
        TIMEOUT: '先查询 status；不要盲目重发播放命令', MUSIC_OPERATION_FAILED: '检查音乐页面与网络；不自动重试或换源' },
    boundaries: '不会导入/切换音源、下载音乐、改动账号或曲库；不会按歌曲名猜测另一首歌。播放状态只证明播放器事实，不能保证设备音量、扬声器或用户已经听见。',
    example: { search: { query: '歌名 歌手', platform: 'wy' }, play: { track_refs: ['使用返回的 track_ref'] },
        lyrics: { track_ref: '使用返回的 track_ref' }, seek: { command: 'seek', position_ms: 60000, expected_entry_id: '使用 status 返回的 entry_id' } }
};

exports.help = async () => MUSIC_HELP;
// 宿主向每次脚本调用注入执行身份；这些控制字段不能进入音乐业务参数或结果。
function musicOptions<T extends object>(params: T): T {
    if (!params || typeof params !== 'object' || Array.isArray(params)) throw new Error('参数必须是对象');
    const copy = { ...params };
    for (const key in copy) if (key.startsWith('__operit_')) delete copy[key];
    return copy;
}
exports.capabilities = async () => Tools.System.music.request('capabilities', {});
exports.search = async (params: MusicRequestInputs['search']) => Tools.System.music.request('search', musicOptions(params));
exports.library = async (params: MusicRequestInputs['library'] = {}) => Tools.System.music.request('library', musicOptions(params));
exports.play = async (params: MusicRequestInputs['play']) => Tools.System.music.request('play', musicOptions(params));
exports.enqueue = async (params: MusicRequestInputs['enqueue']) => Tools.System.music.request('enqueue', musicOptions(params));
exports.lyrics = async (params: MusicRequestInputs['lyrics'] = {}) => Tools.System.music.request('lyrics', musicOptions(params));
exports.status = async () => Tools.System.music.request('status', {});
exports.queue = async (params: MusicRequestInputs['queue'] = {}) => Tools.System.music.request('queue', musicOptions(params));
exports.control = async (params: MusicRequestInputs['control']) => Tools.System.music.request('control', musicOptions(params));
exports.main = exports.help;
