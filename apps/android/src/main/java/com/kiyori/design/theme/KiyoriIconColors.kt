package com.kiyori.design.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** 功能身份色；不承载选中、禁用或错误状态，不读取偏好或创建主题所有者。 */
internal enum class KiyoriIconRole(
    val lightIcon: Color,
    val lightContainer: Color,
    val darkIcon: Color,
    val darkContainer: Color,
) {
    NEUTRAL(Color(0xFF607080), Color(0xFFF1F2F4), Color(0xFFCBD5E1), Color(0xFF343638)),
    BROWSER(Color(0xFF2584E9), Color(0xFFEBF4FD), Color(0xFF7DBAFF), Color(0xFF27313D)),
    LINK(Color(0xFF1491B0), Color(0xFFEAF5F8), Color(0xFF68D4EE), Color(0xFF24363A)),
    ACCOUNT(Color(0xFF34974E), Color(0xFFEDF6EF), Color(0xFF8BDC87), Color(0xFF293729)),
    DOWNLOAD(Color(0xFF079770), Color(0xFFE9F6F2), Color(0xFF58DDB0), Color(0xFF213730)),
    UPLOAD(Color(0xFF649224), Color(0xFFF1F5EB), Color(0xFFB3DC70), Color(0xFF303725)),
    // 扩展降为低饱和梅紫，避免与 AI 蓝、记忆靛紫和成功绿争抢注意力。
    AI(Color(0xFF3D73D9), Color(0xFFEAF1FF), Color(0xFF8CB5FF), Color(0xFF26364F)),
    EXTENSION(Color(0xFF805D83), Color(0xFFF4EDF5), Color(0xFFC8A9D3), Color(0xFF382E3B)),
    MEMORY(Color(0xFF6255A5), Color(0xFFF0EFFA), Color(0xFFB9B0F0), Color(0xFF302F43)),
    FOLDER(Color(0xFFB07C07), Color(0xFFF8F3E9), Color(0xFFFFD16A), Color(0xFF3D3524)),
    DOCUMENT(Color(0xFF427FEB), Color(0xFFEEF3FD), Color(0xFF92B8FF), Color(0xFF2B313D)),
    CODE(Color(0xFF168E96), Color(0xFFEAF5F6), Color(0xFF6FD5D9), Color(0xFF253637)),
    TERMINAL(Color(0xFF657CA8), Color(0xFFF1F3F7), Color(0xFFA9BFEA), Color(0xFF2F323A)),
    IMAGE(Color(0xFFBE6612), Color(0xFFFDF4E7), Color(0xFFFDB55E), Color(0xFF3D2F1E)),
    VIDEO(Color(0xFFD56432), Color(0xFFFBF1ED), Color(0xFFFFA57E), Color(0xFF3D2E27)),
    AUDIO(Color(0xFFD74B88), Color(0xFFFBEFF4), Color(0xFFFF94C5), Color(0xFF3D2B33)),
    VOICE(Color(0xFF764CD6), Color(0xFFF1EBFE), Color(0xFFC3A6FF), Color(0xFF312844)),
    SECURITY(Color(0xFF238A5C), Color(0xFFE9F7F0), Color(0xFF7BDDA9), Color(0xFF22382D)),
    AD_BLOCK(Color(0xFFD24148), Color(0xFFFDEEEF), Color(0xFFFF949A), Color(0xFF3E272A)),
    HISTORY(Color(0xFFB65F0B), Color(0xFFFFF1DD), Color(0xFFFFC16D), Color(0xFF46301A)),
    APPEARANCE(Color(0xFFBA42A2), Color(0xFFFBEFF9), Color(0xFFF49CE0), Color(0xFF3B2837)),
    TOOLS(Color(0xFFC76E2E), Color(0xFFFAF2EC), Color(0xFFFFB978), Color(0xFF3D3126)),
    BACKUP(Color(0xFF676FDF), Color(0xFFF1F2FC), Color(0xFFAEB4FF), Color(0xFF2F303D)),
    // 网络日志与源码都使用冷色系，但网络身份偏蓝、源码偏青，避免相邻入口视觉合并。
    NETWORK(Color(0xFF2877B8), Color(0xFFEAF3FB), Color(0xFF7EB8F0), Color(0xFF263746)),
    WARNING(Color(0xFFA77F10), Color(0xFFF7F3E9), Color(0xFFF7D66C), Color(0xFF3C3624)),
    DANGER(Color(0xFFE45160), Color(0xFFFDEFF1), Color(0xFFFF929D), Color(0xFF3D2B2D)),
    SUCCESS(Color(0xFF30975E), Color(0xFFECF6F1), Color(0xFF7DDD9F), Color(0xFF27372D)),
    FAVORITE(Color(0xFFD64F73), Color(0xFFFDEBF0), Color(0xFFFF9EB8), Color(0xFF452833)),
    STORAGE(Color(0xFF59649E), Color(0xFFEFF0FA), Color(0xFFB0B8EE), Color(0xFF2D2F3F)),
    READING(Color(0xFF40937D), Color(0xFFEEF5F3), Color(0xFF87D8BA), Color(0xFF293731)),
    AUTOMATION(
        resolveKiyoriSemanticColors(KiyoriSemanticTone.CYAN, isDark = false),
        resolveKiyoriSemanticColors(KiyoriSemanticTone.CYAN, isDark = true),
    ),
    BOOKMARK(Color(0xFF566EF0), Color(0xFFF0F2FE), Color(0xFF9EAEFF), Color(0xFF2D2F3D)),
    MEDIA_DISCOVERY(Color(0xFF2675C6), Color(0xFFEDF3FC), Color(0xFF91B9F3), Color(0xFF293649)),
    DIAGNOSTICS(Color(0xFFD45534), Color(0xFFFDEFE9), Color(0xFFFFA288), Color(0xFF3E2A25)),
    SITE_SETTINGS(Color(0xFFAA7952), Color(0xFFF7F3EF), Color(0xFFE8BC94), Color(0xFF39322B)),
    ONBOARDING(Color(0xFF0F83B8), Color(0xFFE8F5FC), Color(0xFF72CEF7), Color(0xFF203540)),
    ABOUT(Color(0xFF3A66B0), Color(0xFFEBF1FC), Color(0xFF93B9F5), Color(0xFF273244)),
    EXIT(Color(0xFFC95181), Color(0xFFFAEFF4), Color(0xFFF799B8), Color(0xFF3C2C31)),
    SETTINGS(Color(0xFF6B7585), Color(0xFFF0F2F5), Color(0xFFB9C1CD), Color(0xFF333840)),
    SCANNER(Color(0xFF52935F), Color(0xFFEDF7EF), Color(0xFFA4DCA8), Color(0xFF29382C));

    private constructor(light: KiyoriSemanticColors, dark: KiyoriSemanticColors) :
        this(light.icon, light.container, dark.icon, dark.container)
}

internal fun resolveKiyoriIconColors(role: KiyoriIconRole, scheme: ColorScheme): KiyoriSemanticColors =
    resolveKiyoriIconColors(role, resolveKiyoriIsDarkSurface(scheme))

internal fun resolveKiyoriIconColors(role: KiyoriIconRole, isDark: Boolean): KiyoriSemanticColors =
    if (isDark) KiyoriSemanticColors(role.darkIcon, role.darkContainer)
    else KiyoriSemanticColors(role.lightIcon, role.lightContainer, lerp(role.lightIcon, Color.Black, 0.24f))

/** Explicit page identity can override a glyph's generic role when the caller owns the color. */
internal fun resolveKiyoriIconColors(
    iconName: String,
    tone: KiyoriSemanticTone,
    isDark: Boolean,
    toneIsAuthoritative: Boolean = false,
): KiyoriSemanticColors =
    if (toneIsAuthoritative) {
        resolveKiyoriSemanticColors(tone, isDark)
    } else {
        kiyoriIconRole(iconName)?.let { resolveKiyoriIconColors(it, isDark) }
            ?: resolveKiyoriSemanticColors(tone, isDark)
    }

/** Filled / Outlined / Rounded / AutoMirrored 的同一图形共享身份；未知的扩展图形交给调用者。 */
internal fun kiyoriIconRole(name: String): KiyoriIconRole? = when (name.substringAfterLast('.')) {
    "FindInPage", "FindReplace", "Language", "OpenInBrowser", "Public", "Search",
    "SearchOff", "Web", "History", "ManageSearch" -> KiyoriIconRole.BROWSER
    "Link", "LinkOff", "QrCode2", "QrCodeScanner", "Share" -> KiyoriIconRole.LINK
    "Badge", "AccountCircle", "AssignmentInd", "Contacts", "Face", "Group",
    "Groups", "People", "Person", "Portrait", "AccountBox", "PersonOutline" -> KiyoriIconRole.ACCOUNT
    "CloudDownload", "Download", "FileDownload", "SaveAlt", "DownloadForOffline" -> KiyoriIconRole.DOWNLOAD
    "CloudUpload", "FileUpload", "Upload", "UploadFile" -> KiyoriIconRole.UPLOAD
    "KiyoriAiSparkle", "Assistant", "AutoAwesome", "Lightbulb", "Psychology",
    "Science", "SmartToy" -> KiyoriIconRole.AI
    "Memory" -> KiyoriIconRole.MEMORY
    "Dashboard", "Extension", "Store" -> KiyoriIconRole.EXTENSION
    "Apps", "BusinessCenter", "Category", "HomeRepairService", "CleaningServices", "CleanHands" -> KiyoriIconRole.TOOLS
    "Widgets" -> KiyoriIconRole.NETWORK
    "CreateNewFolder", "DriveFileMove", "Folder", "FolderCopy", "FolderOpen",
    "FolderSpecial", "SnippetFolder", "WorkOutline", "Workspaces" -> KiyoriIconRole.FOLDER
    "Article", "Description", "EventNote", "InsertDriveFile", "LibraryBooks",
    "NoteAdd", "TextFields", "TextSnippet", "BorderColor", "FactCheck" -> KiyoriIconRole.DOCUMENT
    "Api", "Code", "DataObject", "Difference", "Functions",
    "Html", "Source", "Calculate", "Dataset", "Rule" -> KiyoriIconRole.CODE
    "Keyboard", "Terminal" -> KiyoriIconRole.TERMINAL
    "AddPhotoAlternate", "BrokenImage", "CameraAlt", "Collections", "Crop",
    "Image", "PhotoCamera", "PhotoLibrary", "Screenshot", "ScreenshotMonitor",
    "Wallpaper", "Cameraswitch", "CropFree", "HideImage", "ImageSearch", "PhotoSizeSelectSmall" -> KiyoriIconRole.IMAGE
    "PlayCircle", "Slideshow", "VideoFile", "VideoLibrary", "VideoSettings",
    "Videocam", "LiveTv", "Movie", "OndemandVideo", "SmartDisplay", "Animation", "Hd", "HighQuality", "PlayCircleOutline" -> KiyoriIconRole.VIDEO
    "AudioFile", "Audiotrack", "MusicNote", "Album",
    "Headphones", "LibraryMusic", "QueueMusic", "Equalizer" -> KiyoriIconRole.AUDIO
    "Mic", "MicNone", "MicOff", "RecordVoiceOver", "VolumeOff", "VolumeUp",
    "GraphicEq", "Waves" -> KiyoriIconRole.VOICE
    "Shield" -> KiyoriIconRole.AD_BLOCK
    "AccessibilityNew", "Fingerprint", "Key", "Lock", "LockOpen",
    "Policy", "PrivacyTip", "Security", "Cookie", "VerifiedUser" -> KiyoriIconRole.SECURITY
    "CalendarToday", "DateRange", "HourglassBottom", "HourglassEmpty",
    "SystemUpdate", "PendingActions", "Schedule", "Update", "CalendarMonth", "Timer",
    "WatchLater", "AccessTime" -> KiyoriIconRole.HISTORY
    "AutoFixHigh", "Brightness4", "Brightness6", "BrightnessAuto", "Brush",
    "ColorLens", "DarkMode", "FormatSize", "LightMode", "Palette", "Colorize", "FormatColorFill",
    "FormatColorText", "Highlight", "Style", "WbTwilight" -> KiyoriIconRole.APPEARANCE
    "Build", "DriveFileRenameOutline", "Edit", "EditNote", "Handyman",
    "SettingsApplications", "TouchApp" -> KiyoriIconRole.TOOLS
    "Archive", "Backup", "FolderZip", "Restore", "Save",
    "SaveAs", "Unarchive", "CloudSync", "SettingsBackupRestore" -> KiyoriIconRole.BACKUP
    "Bluetooth", "Cloud", "CloudOff", "CloudQueue", "DesktopWindows",
    "DeviceHub", "Devices", "Dns", "Hub", "NetworkCheck",
    "PhoneAndroid", "Router", "Sensors", "SettingsEthernet", "Smartphone",
    "Wifi", "WifiOff", "Cast", "Computer", "Lan", "ScreenShare", "VpnKey" -> KiyoriIconRole.NETWORK
    "FlashOn", "Notifications", "NotificationsActive", "PriorityHigh", "Warning",
    "WarningAmber", "WbSunny", "Whatshot", "LocalFireDepartment", "FlashlightOff",
    "FlashlightOn", "Bolt", "ReportProblem", "RunningWithErrors" -> KiyoriIconRole.WARNING
    "Block", "Delete", "DeleteForever", "DeleteOutline", "DeleteSweep",
    "Error", "ErrorOutline", "FolderOff", "PictureAsPdf" -> KiyoriIconRole.DANGER
    "Android", "CheckCircle", "CheckCircleOutline", "PlaylistAddCheck", "RestoreFromTrash",
    "TableChart", "TableView", "ThumbUp", "DoneAll" -> KiyoriIconRole.SUCCESS
    "BookmarkAdded", "BookmarkAdd", "Favorite", "FavoriteBorder", "PushPin", "Star", "StarOutline", "StarBorder", "StarHalf" -> KiyoriIconRole.FAVORITE
    "Bookmarks", "Bookmark", "BookmarkBorder", "CollectionsBookmark" -> KiyoriIconRole.BOOKMARK
    "Radar", "Explore", "Subscriptions", "RssFeed" -> KiyoriIconRole.MEDIA_DISCOVERY
    "BugReport" -> KiyoriIconRole.DIAGNOSTICS
    "Tune", "WebAsset" -> KiyoriIconRole.SITE_SETTINGS
    "ExitToApp", "Logout" -> KiyoriIconRole.EXIT
    "Info" -> KiyoriIconRole.ABOUT
    "Settings", "DisplaySettings" -> KiyoriIconRole.SETTINGS
    "Class", "CreditCard", "Inventory2", "Label", "SdCard", "Storage",
    "Tag", "Token", "Paid", "Payment", "Sell", "ShoppingCart" -> KiyoriIconRole.STORAGE
    "AddComment", "Book", "Call", "Chat", "ChatBubble",
    "Comment", "Email", "Forum", "MenuBook", "Message",
    "PermPhoneMsg", "Sms", "Translate", "ChatBubbleOutline", "Lyrics", "Subtitles", "AutoStories", "School" -> KiyoriIconRole.READING
    "AccountTree", "Analytics", "AutoMode", "BarChart", "Loop",
    "Reorder", "Repeat", "Segment", "Speed", "Leaderboard", "Autorenew", "CallSplit", "Merge", "Route", "Sync", "Timeline" -> KiyoriIconRole.AUTOMATION
    "DocumentScanner" -> KiyoriIconRole.SCANNER
    // 编辑器排版、定位和播放控制默认使用中性色；显式状态或媒体前景仍由调用方优先持有。
    "AlignHorizontalCenter", "AlignHorizontalLeft", "AlignHorizontalRight", "ArrowDropUp", "ArrowLeft", "ArrowRight",
    "AspectRatio", "ClearAll", "Compress", "ContentCut", "CopyAll", "Create", "FilterAlt", "FilterList", "Flight",
    "FormatAlignJustify", "FormatIndentIncrease", "FormatItalic", "FormatLineSpacing", "FormatListNumbered",
    "FormatUnderlined", "Gesture", "GridOn", "Height", "ImportExport", "IosShare", "LineWeight", "LocationSearching",
    "MenuOpen", "Numbers", "PauseCircleOutline", "PowerSettingsNew", "Replay", "Shortcut",
    "SpaceBar", "Spellcheck", "StopCircle", "StrikethroughS", "TableRows", "Title", "Toc", "TrackChanges", "UnfoldMore",
    "ViewAgenda", "ViewCarousel", "ViewHeadline", "ViewInAr" -> KiyoriIconRole.NEUTRAL
    "AcUnit", "Add", "AddBox", "AddCircleOutline", "AddToHomeScreen",
    "AppShortcut", "ArrowBack", "ArrowDownward", "ArrowDropDown", "ArrowForward",
    "ArrowUpward", "AttachFile", "BatteryChargingFull", "Cancel", "Check",
    "Checklist", "ChevronLeft", "ChevronRight", "Clear", "Close",
    "ContentCopy", "ContentPaste", "ContentPasteOff", "CropSquare", "Dehaze",
    "Deselect", "DirectionsRun", "Done", "DragHandle", "ExpandLess",
    "ExpandMore", "FiberManualRecord", "FileCopy", "FileOpen", "FlipToBack",
    "FormatListBulleted", "Fullscreen", "FullscreenExit", "Grain", "GridView",
    "Help", "HelpOutline", "Home", "InstallMobile",
    "KeyboardArrowDown", "KeyboardArrowLeft", "KeyboardArrowRight", "KeyboardArrowUp", "Launch",
    "Layers", "List", "LocationOff", "LocationOn", "Login",
    "Menu", "Minimize", "MoreHoriz", "MoreVert", "MyLocation", "PanTool", "Print",
    "NavigateBefore", "NavigateNext", "NewReleases", "OpenInFull", "OpenInNew",
    "Pause", "Phone", "PictureInPictureAlt", "PlayArrow", "RadioButtonUnchecked",
    "Redo", "Refresh", "Remove", "RemoveCircleOutline", "Reply",
    "RestartAlt", "SelectAll", "Send", "SkipNext", "SkipPrevious", "Sort",
    "Stop", "SubdirectoryArrowRight", "Summarize", "SwapHoriz", "SwapVert",
    "SyncAlt", "ToggleOn", "Undo", "VerticalAlignBottom", "VerticalAlignTop",
    "ViewList", "Visibility", "VisibilityOff", "WaterDrop", "ZoomIn",
    "ZoomOut", "FastForward", "FastRewind", "LooksOne", "PlaylistAdd", "PlaylistPlay",
    "RepeatOne", "ScreenRotation", "Shuffle" -> KiyoriIconRole.NEUTRAL
    else -> null
}
