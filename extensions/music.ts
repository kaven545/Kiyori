/* METADATA
{
    "name": "music",
    "api_version": "2.0.0",
    "display_name": {
        "zh": "内置音乐助手",
        "en": "Kiyori Music"
    },
    "description": {
        "zh": "调用 Kiyori 内置音乐播放器：多平台聚合/单源搜索（歌曲/歌单/专辑/歌手）、探索排行榜与推荐歌单、播放与队列管理、倍速与睡眠定时、读取原文/译文/罗马音歌词与热门评论、管理收藏与自建歌单。首次阅读 help；复用用户音源，不向 AI 暴露密钥。",
        "en": "Search songs/playlists/albums/artists across platforms, explore charts and featured playlists, control playback/queue/speed/sleep timer, read original/translated/romanized lyrics and public comments, and manage favorites/playlists via Kiyori's shared music player without exposing credentials."
    },
    "enabledByDefault": true,
    "category": "Media",
    "tools": [
        {
            "name": "help",
            "description": {
                "zh": "开始使用音乐能力前阅读流程、状态、引用机制和错误恢复说明。",
                "en": "Read the workflow, playback states, reference lifecycle and error recovery before using music tools."
            },
            "parameters": []
        },
        {
            "name": "capabilities",
            "description": {
                "zh": "读取已启用音源的平台/音质能力、当前音质、默认搜索音源、倍速、睡眠定时与曲库计数；不返回私有音源链接，不修改配置。",
                "en": "Read enabled source capabilities, preferred quality, default search platform, speed, sleep timer and library counts without exposing private URLs."
            },
            "parameters": []
        },
        {
            "name": "search",
            "description": {
                "zh": "搜索歌曲、歌单、专辑或歌手。省略 platform 时自动使用用户设置的默认搜索音源（支持 all 聚合或 wy/tx/kg/kw/mg 单源）。歌曲返回 track_ref，歌单/专辑/歌手返回 catalog_ref（可用 discover kind=catalog 展开歌曲）。核对歌手/专辑/版本后再播放。",
                "en": "Search songs, playlists, albums or artists. Defaults to the user's configured default search platform (including all/wy/tx/kg/kw/mg). Returns track_ref for songs and catalog_ref for playlists/albums/artists."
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
                        "zh": "all 聚合/wy 网易云/tx QQ/kg 酷狗/kw 酷我/mg 咪咕；省略使用用户默认搜索音源",
                        "en": "all, wy, tx, kg, kw or mg; omit to use the user's default search platform."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "type",
                    "description": {
                        "zh": "song 歌曲(默认)/playlist 歌单/album 专辑/artist 歌手",
                        "en": "song (default), playlist, album or artist."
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
            "name": "discover",
            "description": {
                "zh": "探索音乐排行榜、发现广场推荐歌单、实时热搜词，或展开 catalog_ref（歌单/专辑/歌手）获取歌曲 track_ref。",
                "en": "Explore multi-platform charts, featured playlists, hot search keywords, or expand a catalog_ref into playable track_refs."
            },
            "parameters": [
                {
                    "name": "kind",
                    "description": {
                        "zh": "charts 榜单列表/chart_tracks 榜单歌曲/playlists 发现歌单/catalog 展开目录/hot_search 热搜榜",
                        "en": "charts, chart_tracks, playlists, catalog or hot_search."
                    },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "platform",
                    "description": {
                        "zh": "wy/tx/kg/kw（hot_search 还支持 mg/all），省略跟随用户偏好",
                        "en": "wy, tx, kg or kw (hot_search also accepts mg/all)."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "chart_id",
                    "description": {
                        "zh": "kind=chart_tracks 时必填，来自 charts 返回的 chart_id",
                        "en": "Required for chart_tracks; use chart_id from charts."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "catalog_ref",
                    "description": {
                        "zh": "kind=catalog 时必填，来自 search 或 discover(playlists) 返回的 catalog_ref",
                        "en": "Required for catalog; use catalog_ref from search or discover(playlists)."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "category",
                    "description": {
                        "zh": "kind=playlists 可选分类（网易云支持：全部/华语/流行/欧美/日语/韩语/说唱/摇滚/民谣/电子/轻音乐/ACG/古风等）",
                        "en": "Optional playlist category for NetEase playlists."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "order",
                    "description": {
                        "zh": "kind=playlists 排序：hot(默认)/new",
                        "en": "Sort order for playlists: hot (default) or new."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "page",
                    "description": {
                        "zh": "1..1000 页，默认 1",
                        "en": "Page 1..1000, default 1."
                    },
                    "type": "number",
                    "required": false
                }
            ]
        },
        {
            "name": "library",
            "description": {
                "zh": "只读查询收藏、播放历史、自建歌单或歌单内歌曲，返回 track_ref。",
                "en": "Read favorites, playback history, user playlists or playlist tracks and return track_refs."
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
                        "zh": "collection=playlist 时必填，使用 playlists 返回的 list_id",
                        "en": "Required for collection=playlist; use list_id from playlists."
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
            "name": "manage_library",
            "description": {
                "zh": "按用户明确要求管理收藏与自建歌单：收藏/取消收藏、新建/重命名歌单、添加/移除歌单歌曲。不会删除本地文件或歌单。",
                "en": "Manage favorites and user playlists when explicitly requested: favorite/unfavorite, create/rename playlist, add/remove playlist tracks. Never deletes local files or playlists."
            },
            "parameters": [
                {
                    "name": "command",
                    "description": {
                        "zh": "favorite/unfavorite/create_playlist/rename_playlist/add_to_playlist/remove_from_playlist",
                        "en": "Library management command."
                    },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "track_refs",
                    "description": {
                        "zh": "favorite/unfavorite/add_to_playlist/remove_from_playlist 必填，1..50 个 track_ref",
                        "en": "Required for track operations; 1..50 track_ref values."
                    },
                    "type": "array",
                    "required": false
                },
                {
                    "name": "list_id",
                    "description": {
                        "zh": "rename_playlist/add_to_playlist/remove_from_playlist 必填",
                        "en": "Required for playlist modification commands."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "name",
                    "description": {
                        "zh": "create_playlist/rename_playlist 必填，1..80 字符",
                        "en": "Playlist name (1..80 characters)."
                    },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "play",
            "description": {
                "zh": "用已返回的 track_ref 替换音乐队列并开始播放；只在用户要求播放时调用。接受不代表出声，随后查询 status，不重试 play 来轮询。不改变音源、音质、模式和音量。",
                "en": "Replace the music queue with returned track_refs and start only when requested. Acceptance does not mean audible playback; query status instead of repeating play."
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
                        "en": "Optional current entry identity check."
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
                "en": "Append track references; next=true inserts after the current entry. Does not start playback automatically."
            },
            "parameters": [
                {
                    "name": "track_refs",
                    "description": {
                        "zh": "1..50 个查询返回的 track_ref",
                        "en": "1..50 track_ref values returned by a query."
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
                        "en": "Optional current entry identity check."
                    },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "lyrics",
            "description": {
                "zh": "读取歌曲原文、翻译或罗马音歌词，不需要先播放。首次用 track_ref 或省略以读取当前歌曲；返回歌词快照 lyric_ref。续页只传 lyric_ref 和 next_offset。",
                "en": "Read original, translated or romanized lyrics without starting playback. Continue long lyrics using lyric_ref and next_offset."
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
                        "en": "Returned lyrics snapshot, valid for 5 minutes."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "kind",
                    "description": {
                        "zh": "original(默认)/translation/romanized；不生成缺失内容",
                        "en": "original (default), translation or romanized."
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
            "name": "comments",
            "description": {
                "zh": "只读查询当前歌曲或指定 track_ref 的热门/最新公开评论。",
                "en": "Read public hot or latest comments for the current track or a given track_ref."
            },
            "parameters": [
                {
                    "name": "track_ref",
                    "description": {
                        "zh": "可选歌曲引用；省略时读取当前播放歌曲",
                        "en": "Optional track_ref; omits to read comments for current track."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "sort",
                    "description": {
                        "zh": "hot 热门(默认)/latest 最新",
                        "en": "hot (default) or latest."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "page",
                    "description": {
                        "zh": "1..50 页，默认 1",
                        "en": "Page 1..50, default 1."
                    },
                    "type": "number",
                    "required": false
                }
            ]
        },
        {
            "name": "status",
            "description": {
                "zh": "读取唯一播放器当前事实（状态、进度、时长、音量、倍速、睡眠定时、是否已收藏与当前曲目）。resolving/buffering 不代表已出声；error 明确失败；suspended 表示运行时未被音乐占用。",
                "en": "Read facts from the shared player including state, position, duration, volume, speed, sleep timer, favorite status and current track."
            },
            "parameters": []
        },
        {
            "name": "queue",
            "description": {
                "zh": "分页读取音乐队列与当前状态。entry_id 区分重复歌曲；select/remove/move 使用该 ID。",
                "en": "Read a page of queue entries and current state. Use entry_id for select/remove/move."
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
                "zh": "控制当前音乐：pause/resume/stop/next/previous/select/remove/move/seek/volume/repeat/speed/sleep_timer；暂停或停止不操作视频。",
                "en": "Control music with pause/resume/stop/next/previous/select/remove/move/seek/volume/repeat/speed/sleep_timer. Does not affect video on pause/stop."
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
                        "zh": "select/remove/move 必填，来自 queue",
                        "en": "Required for select/remove/move; use an ID returned by queue."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "to_index",
                    "description": {
                        "zh": "move 必填，目标 0-based 队列下标",
                        "en": "Required for move; target zero-based queue index."
                    },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "expected_entry_id",
                    "description": {
                        "zh": "可选；seek/next 等根据旧状态决策时建议提供",
                        "en": "Optional current entry identity check."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "position_ms",
                    "description": {
                        "zh": "seek 必填，非负整数，不能超过时长",
                        "en": "Required for seek; nonnegative integer not exceeding duration."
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
                        "en": "Required for repeat: off, one, all, shuffle or single."
                    },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "speed",
                    "description": {
                        "zh": "speed 必填，0.5..2.0 播放倍速",
                        "en": "Required for speed; finite number from 0.5 to 2.0."
                    },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "minutes",
                    "description": {
                        "zh": "sleep_timer 必填，0..480 分钟（0 为关闭定时）",
                        "en": "Required for sleep_timer; integer minutes 0..480 (0 disables)."
                    },
                    "type": "number",
                    "required": false
                }
            ]
        }
    ]
}
*/

import type { MusicRequestInputs } from './types/music';

const MUSIC_HELP = {
    workflow: [
        'capabilities 检查当前音源、默认搜索音源、音质、倍速和睡眠定时',
        'search（歌曲/歌单/专辑/歌手）、discover（榜单/发现歌单/热搜/展开 catalog_ref）或 library 查询歌曲，核对歌手/版本后使用 track_ref',
        '用户要求播放时调用 play；仅排队调用 enqueue；需要收藏或整理歌单时用 manage_library',
        'status 确认当前状态；resolving/buffering 时稍后再查，不能重复 play',
        'lyrics 读取原文/翻译/罗马音，不必播放；按 lyric_ref + next_offset 续页直到 complete=true；comments 读取热门/最新公开评论',
    ],
    references: 'track_ref 与 catalog_ref 各自最多保留 256 项、30 分钟，应用进程退出即失效；失效重新查询。entry_id 属于队列条目，可区分同一歌的重复项。',
    lyrics: '歌词快照最多 8 份、总计 2 Mi 字符、5 分钟。original/translation/romanized 分别分页，使用 UTF-16 字符偏移 next_offset，不自行计算偏移。available=false 表示平台没有提供，不应编造。',
    errors: {
        STALE_TRACK_REF: '重新搜索或读 library/queue/discover',
        STALE_CATALOG_REF: '重新搜索或读 discover 获取 catalog_ref',
        STALE_LYRIC_REF: '从 track_ref 和 offset=0 重新获取',
        CURRENT_TRACK_CHANGED: '重新读取 status 后决定操作',
        STALE_QUEUE_ENTRY: '重新读取 queue',
        SOURCE_REQUIRED: '用户在音乐设置导入并启用 LX 音源',
        PLATFORM_UNSUPPORTED: '查看 capabilities，由用户明确决定平台或音源',
        QUALITY_UNSUPPORTED: '在音乐设置选择当前音源支持的音质',
        SEEK_UNAVAILABLE: '等待就绪或显式恢复音乐',
        SPEED_UNAVAILABLE: '需先处于音乐播放态再调速',
        TIMEOUT: '先查询 status；不要盲目重发播放命令',
        MUSIC_OPERATION_FAILED: '检查音乐页面与网络；不自动重试或换源',
    },
    boundaries: '不会导入/切换音源、下载文件、删除本地文件/歌单或改动账号；不会按歌曲名猜测另一首歌。播放状态只证明播放器事实，不能保证设备音量、扬声器或用户已经听见。',
    example: {
        search: { query: '歌名 歌手', platform: 'all', type: 'song' },
        discover_charts: { kind: 'charts', platform: 'wy' },
        discover_catalog: { kind: 'catalog', catalog_ref: '使用返回的 catalog_ref' },
        play: { track_refs: ['使用返回的 track_ref'] },
        lyrics: { track_ref: '使用返回的 track_ref', kind: 'original' },
        comments: { sort: 'hot', page: 1 },
        sleep_timer: { command: 'sleep_timer', minutes: 30 },
        seek: { command: 'seek', position_ms: 60000, expected_entry_id: '使用 status 返回的 entry_id' },
    },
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
exports.discover = async (params: MusicRequestInputs['discover']) => Tools.System.music.request('discover', musicOptions(params));
exports.library = async (params: MusicRequestInputs['library'] = {}) => Tools.System.music.request('library', musicOptions(params));
exports.manage_library = async (params: MusicRequestInputs['manage_library']) => Tools.System.music.request('manage_library', musicOptions(params));
exports.play = async (params: MusicRequestInputs['play']) => Tools.System.music.request('play', musicOptions(params));
exports.enqueue = async (params: MusicRequestInputs['enqueue']) => Tools.System.music.request('enqueue', musicOptions(params));
exports.lyrics = async (params: MusicRequestInputs['lyrics'] = {}) => Tools.System.music.request('lyrics', musicOptions(params));
exports.comments = async (params: MusicRequestInputs['comments'] = {}) => Tools.System.music.request('comments', musicOptions(params));
exports.status = async () => Tools.System.music.request('status', {});
exports.queue = async (params: MusicRequestInputs['queue'] = {}) => Tools.System.music.request('queue', musicOptions(params));
exports.control = async (params: MusicRequestInputs['control']) => Tools.System.music.request('control', musicOptions(params));
exports.main = exports.help;
