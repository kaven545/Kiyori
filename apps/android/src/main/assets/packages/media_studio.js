"use strict";
/* METADATA
{
    "name": "media_studio",
    "display_name": {
        "zh": "音视频剪辑工作台",
        "en": "Kiyori Media Studio"
    },
    "description": {
        "zh": "与用户共用 Kiyori 内置剪映级多轨音视频剪辑工作台：查看和编辑实时时间轴、导入视频/图片/配乐、裁剪分割变速、调色滤镜、转场、文字与 SRT 字幕、智能去气口/场景/节拍识别及渲染导出。",
        "en": "Collaborate with the user on Kiyori's shared multi-track audio/video editing studio: inspect live timeline state, import clips/audio, trim/split/speed, color grade & filters, transitions, text & SRT subtitles, smart analysis, and render exports."
    },
    "enabledByDefault": true,
    "category": "Media",
    "tools": [
        {
            "name": "help",
            "description": { "zh": "阅读人机协同剪辑工作台操作说明与支持参数。", "en": "Read workflow instructions and supported parameters for Media Studio." },
            "parameters": []
        },
        {
            "name": "get_state",
            "description": { "zh": "获取当前打开的剪辑工程完整实时状态（视频轨、画中画、音轨、文字字幕、标记、播放头与画布规格）。", "en": "Read the live state of the active studio project (tracks, clips, overlays, audio, text, markers, playhead, canvas)." },
            "parameters": []
        },
        {
            "name": "list_projects",
            "description": { "zh": "列出本地保存的所有剪辑工程草稿及当前工程 ID。", "en": "List all saved local studio draft projects." },
            "parameters": []
        },
        {
            "name": "create_project",
            "description": { "zh": "创建新的剪辑工程并切换为当前实时编辑目标。", "en": "Create a new studio project and make it active." },
            "parameters": [
                { "name": "name", "description": { "zh": "工程名称", "en": "Project name" }, "type": "string", "required": false },
                { "name": "aspect", "description": { "zh": "画布比例：16:9 / 9:16 / 1:1 / 4:3 / 3:4 / 21:9 / ORIGINAL", "en": "Canvas aspect ratio" }, "type": "string", "required": false },
                { "name": "fps", "description": { "zh": "帧率 24..60", "en": "Frame rate 24..60" }, "type": "number", "required": false },
                { "name": "resolution", "description": { "zh": "480P / 720P / 1080P / 2K / 4K", "en": "Resolution preset" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "open_project",
            "description": { "zh": "打开指定 ID 的已有剪辑工程草稿。", "en": "Open an existing studio project by ID." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "工程 ID", "en": "Project ID" }, "type": "string", "required": true }
            ]
        },
        {
            "name": "add_clip",
            "description": { "zh": "导入本地视频或图片到主视频轨或画中画轨（自动探测分辨率与时长）。", "en": "Import a local video or image file to the main track or overlay/PiP track." },
            "parameters": [
                { "name": "path", "description": { "zh": "存在的本地绝对文件路径", "en": "Existing absolute local file path" }, "type": "string", "required": true },
                { "name": "track", "description": { "zh": "main（默认）或 overlay", "en": "main (default) or overlay" }, "type": "string", "required": false },
                { "name": "timeline_start_ms", "description": { "zh": "画中画起始毫秒（可选）", "en": "Overlay start time in ms" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "edit_clip",
            "description": { "zh": "调整视频片段裁剪、变速、倒放、音量、滤镜、调色、旋转镜像与转场。", "en": "Edit video clip trim, speed, reverse, volume, filter, color grading, transform, and transition." },
            "parameters": [
                { "name": "clip_id", "description": { "zh": "来自 get_state 的片段 ID", "en": "Clip ID from get_state" }, "type": "string", "required": true },
                { "name": "trim_start_ms", "description": { "zh": "源起点毫秒", "en": "Trim start ms" }, "type": "number", "required": false },
                { "name": "trim_end_ms", "description": { "zh": "源终点毫秒", "en": "Trim end ms" }, "type": "number", "required": false },
                { "name": "speed", "description": { "zh": "倍速 0.25..4.0", "en": "Speed 0.25..4.0" }, "type": "number", "required": false },
                { "name": "reverse", "description": { "zh": "是否倒放", "en": "Reverse clip" }, "type": "boolean", "required": false },
                { "name": "volume", "description": { "zh": "音量 0..2.0", "en": "Volume 0..2.0" }, "type": "number", "required": false },
                { "name": "muted", "description": { "zh": "是否静音", "en": "Mute audio" }, "type": "boolean", "required": false },
                { "name": "filter_preset", "description": { "zh": "NONE/CINEMATIC/WARM_SUNSET/COOL_CYBER/VINTAGE_FILM/BW_NOIR/FRESH_VLOG/VIVID_HDR/JAPANESE_SOFT/MOODY_DARK", "en": "Filter preset" }, "type": "string", "required": false },
                { "name": "filter_intensity", "description": { "zh": "滤镜强度 0..1", "en": "Filter intensity 0..1" }, "type": "number", "required": false },
                { "name": "brightness", "description": { "zh": "亮度 -0.5..0.5", "en": "Brightness" }, "type": "number", "required": false },
                { "name": "contrast", "description": { "zh": "对比度 0.2..2.0", "en": "Contrast" }, "type": "number", "required": false },
                { "name": "saturation", "description": { "zh": "饱和度 0..2.5", "en": "Saturation" }, "type": "number", "required": false },
                { "name": "temperature", "description": { "zh": "色温 -1..1", "en": "Color temperature" }, "type": "number", "required": false },
                { "name": "transition_out", "description": { "zh": "NONE/FADE/DISSOLVE/WIPE_LEFT/WIPE_RIGHT/SLIDE_UP/SLIDE_LEFT/ZOOM_IN/CIRCLE_OPEN/RADIAL", "en": "Outgoing transition" }, "type": "string", "required": false },
                { "name": "transition_duration_ms", "description": { "zh": "转场时长 200..2000 毫秒", "en": "Transition duration ms" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "split_clip",
            "description": { "zh": "按源素材毫秒位置将视频片段一分为二。", "en": "Split a video clip at a source timestamp in ms." },
            "parameters": [
                { "name": "clip_id", "description": { "zh": "片段 ID", "en": "Clip ID" }, "type": "string", "required": true },
                { "name": "at_source_ms", "description": { "zh": "源素材切割毫秒位置", "en": "Source split position in ms" }, "type": "number", "required": true }
            ]
        },
        {
            "name": "delete_clip",
            "description": { "zh": "删除指定主轨视频片段。", "en": "Delete a main track clip by ID." },
            "parameters": [
                { "name": "clip_id", "description": { "zh": "片段 ID", "en": "Clip ID" }, "type": "string", "required": true }
            ]
        },
        {
            "name": "add_audio",
            "description": { "zh": "添加背景音乐、配音或音效到音频轨道。", "en": "Add BGM, voiceover, or SFX audio file to an audio track." },
            "parameters": [
                { "name": "path", "description": { "zh": "本地绝对音频文件路径", "en": "Absolute local audio file path" }, "type": "string", "required": true },
                { "name": "timeline_start_ms", "description": { "zh": "时间轴起点毫秒", "en": "Timeline start ms" }, "type": "number", "required": false },
                { "name": "volume", "description": { "zh": "音量 0..2.0", "en": "Volume 0..2.0" }, "type": "number", "required": false },
                { "name": "fade_in_ms", "description": { "zh": "淡入毫秒", "en": "Fade in ms" }, "type": "number", "required": false },
                { "name": "fade_out_ms", "description": { "zh": "淡出毫秒", "en": "Fade out ms" }, "type": "number", "required": false },
                { "name": "voice_enhance", "description": { "zh": "开启人声清晰增强", "en": "Enable voice clarity enhancement" }, "type": "boolean", "required": false },
                { "name": "loudness_normalize", "description": { "zh": "开启广播响度标准化", "en": "Enable EBU R128 loudness normalization" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "add_text",
            "description": { "zh": "在时间轴上添加标题、花字或字幕。", "en": "Add a title, lower-third, or subtitle item onto the text track." },
            "parameters": [
                { "name": "text", "description": { "zh": "显示文本（支持中文与 Emoji）", "en": "Display text" }, "type": "string", "required": true },
                { "name": "start_ms", "description": { "zh": "开始毫秒", "en": "Start ms" }, "type": "number", "required": false },
                { "name": "end_ms", "description": { "zh": "结束毫秒", "en": "End ms" }, "type": "number", "required": false },
                { "name": "x", "description": { "zh": "水平归一化坐标 0.05..0.95", "en": "Normalized X position" }, "type": "number", "required": false },
                { "name": "y", "description": { "zh": "垂直归一化坐标 0.08..0.94", "en": "Normalized Y position" }, "type": "number", "required": false },
                { "name": "font_size", "description": { "zh": "字号 18..96", "en": "Font size" }, "type": "number", "required": false },
                { "name": "style", "description": { "zh": "SUBTITLE_CLASSIC/SUBTITLE_PILL/TITLE_CINEMA/VLOG_YELLOW/BADGE_ACCENT/MINIMAL_LIGHT", "en": "Style preset" }, "type": "string", "required": false },
                { "name": "animation", "description": { "zh": "NONE/FADE/POP/SLIDE_UP", "en": "Animation" }, "type": "string", "required": false },
                { "name": "is_subtitle", "description": { "zh": "是否归类为字幕", "en": "Mark as subtitle" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "import_srt",
            "description": { "zh": "将标准 SRT 字幕文本批量导入当前时间轴。", "en": "Import standard SRT subtitle content onto the timeline." },
            "parameters": [
                { "name": "srt", "description": { "zh": "SRT 格式字幕内容", "en": "SRT subtitle text" }, "type": "string", "required": true },
                { "name": "replace_existing", "description": { "zh": "是否替换现有字幕（默认 true）", "en": "Replace existing subtitles (default true)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "set_canvas",
            "description": { "zh": "设置工程画布比例、背景模糊、帧率与目标分辨率。", "en": "Set canvas aspect ratio, blur background fill, fps, and resolution." },
            "parameters": [
                { "name": "aspect", "description": { "zh": "16:9 / 9:16 / 1:1 / 4:3 / 3:4 / 21:9 / ORIGINAL", "en": "Aspect ratio" }, "type": "string", "required": false },
                { "name": "blur_background", "description": { "zh": "开启背景高斯模糊填充", "en": "Enable blurred background fill" }, "type": "boolean", "required": false },
                { "name": "fps", "description": { "zh": "帧率 24..60", "en": "FPS" }, "type": "number", "required": false },
                { "name": "resolution", "description": { "zh": "480P / 720P / 1080P / 2K / 4K", "en": "Resolution" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "analyze",
            "description": { "zh": "触发智能分析任务：silence_cut（去静音气口）、scene_detect（识别镜头切点）、beat_detect（音频卡点）、auto_subtitles（语音转字幕）。", "en": "Trigger smart analysis: silence_cut, scene_detect, beat_detect, or auto_subtitles." },
            "parameters": [
                { "name": "mode", "description": { "zh": "silence_cut / scene_detect / beat_detect / auto_subtitles", "en": "Analysis mode" }, "type": "string", "required": true },
                { "name": "auto_split", "description": { "zh": "仅 scene_detect 有效：是否自动按分镜切割", "en": "Auto-split clips on detected scene cuts" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "undo",
            "description": { "zh": "撤销当前工程最近一次编辑操作。", "en": "Undo the most recent timeline edit." },
            "parameters": []
        },
        {
            "name": "export",
            "description": { "zh": "将当前多轨剪辑工程通过内置 FFmpeg 渲染导出为成品文件（MP4/MOV/GIF/M4A/MP3/WAV/SRT）。", "en": "Render and export the active studio project via FFmpeg." },
            "parameters": [
                { "name": "format", "description": { "zh": "MP4（默认）/ MOV / GIF / M4A / MP3 / WAV / SRT", "en": "Export format" }, "type": "string", "required": false },
                { "name": "resolution", "description": { "zh": "480P / 720P / 1080P / 2K / 4K", "en": "Resolution" }, "type": "string", "required": false },
                { "name": "fps", "description": { "zh": "帧率 15..60", "en": "FPS" }, "type": "number", "required": false },
                { "name": "video_bitrate_mbps", "description": { "zh": "视频码率 Mbps（1..40）", "en": "Video bitrate Mbps" }, "type": "number", "required": false },
                { "name": "output_path", "description": { "zh": "可选绝对输出路径（必须不存在）；留空则自动保存到 Download/Kiyori/MediaStudio/", "en": "Optional non-existing absolute output path" }, "type": "string", "required": false }
            ]
        }
    ]
}
*/
Object.defineProperty(exports, "__esModule", { value: true });

function cleanOptions(params) {
    if (!params || typeof params !== "object" || Array.isArray(params)) return {};
    const copy = { ...params };
    for (const key in copy) {
        if (key.startsWith("__operit_")) delete copy[key];
    }
    return copy;
}

async function studioCall(action, params) {
    return Tools.System.mediaStudio.request(action, cleanOptions(params));
}

exports.help = async () => ({
    workflow: [
        "1. 先调用 get_state 查看用户当前剪辑工程中的片段 ID、时长、音轨和文字字幕。",
        "2. 与用户协同编辑：可调用 add_clip / edit_clip / split_clip / add_audio / add_text / import_srt / set_canvas / analyze。",
        "3. 所有修改立即同步到「工具箱 → 音视频处理」界面，并记录到协作历史与撤销栈（可随时 undo）。",
        "4. 用户确认后可调用 export 渲染成品（支持 MP4/MOV/GIF/M4A/MP3/WAV/SRT），默认输出到 Download/Kiyori/MediaStudio/。"
    ]
});

exports.get_state = async () => studioCall("get_state", {});
exports.list_projects = async () => studioCall("list_projects", {});
exports.create_project = async (params) => studioCall("create_project", params);
exports.open_project = async (params) => studioCall("open_project", params);
exports.add_clip = async (params) => studioCall("add_clip", params);
exports.edit_clip = async (params) => studioCall("edit_clip", params);
exports.split_clip = async (params) => studioCall("split_clip", params);
exports.delete_clip = async (params) => studioCall("delete_clip", params);
exports.add_audio = async (params) => studioCall("add_audio", params);
exports.add_text = async (params) => studioCall("add_text", params);
exports.import_srt = async (params) => studioCall("import_srt", params);
exports.set_canvas = async (params) => studioCall("set_canvas", params);
exports.analyze = async (params) => studioCall("analyze", params);
exports.undo = async () => studioCall("undo", {});
exports.export = async (params) => studioCall("export", params);
exports.main = exports.help;
