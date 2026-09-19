package com.kiyori.design.theme

import androidx.compose.ui.graphics.Color

/** 功能身份色；不承载选中、禁用或错误状态，不读取偏好或创建主题所有者。 */
internal enum class KiyoriIconRole(
    val lightIcon: Color,
    val lightContainer: Color,
    val darkIcon: Color,
    val darkContainer: Color,
) {
    NEUTRAL(Color(0xFF515D6B), Color(0xFFEDF0F3), Color(0xFFC0C9D4), Color(0xFF2B323B)),
    BROWSER(Color(0xFF256DB0), Color(0xFFE8F1FB), Color(0xFF98C6F3), Color(0xFF203449)),
    LINK(Color(0xFF277E9B), Color(0xFFE5F2F7), Color(0xFF89CFDF), Color(0xFF203941)),
    ACCOUNT(Color(0xFF377A58), Color(0xFFE8F3EB), Color(0xFF9CD5AF), Color(0xFF253B2D)),
    DOWNLOAD(Color(0xFF167A68), Color(0xFFE4F3EE), Color(0xFF7DD5BE), Color(0xFF1D3B33)),
    UPLOAD(Color(0xFF527641), Color(0xFFECF3E6), Color(0xFFB2D395), Color(0xFF303C25)),
    AI(Color(0xFF7255AC), Color(0xFFF0EBF9), Color(0xFFC3AFF0), Color(0xFF332B48)),
    EXTENSION(Color(0xFF5E3A8A), Color(0xFFEEE8F4), Color(0xFFCBB8E2), Color(0xFF2D2238)),
    FOLDER(Color(0xFFA66C17), Color(0xFFFFF2D5), Color(0xFFF0CB78), Color(0xFF40351F)),
    DOCUMENT(Color(0xFF41649C), Color(0xFFEBEFF8), Color(0xFFA9C2EC), Color(0xFF2A3347)),
    CODE(Color(0xFF367C83), Color(0xFFE6F2F3), Color(0xFF91CFD3), Color(0xFF243A3D)),
    TERMINAL(Color(0xFF57657D), Color(0xFFEBEFF5), Color(0xFFB4C2D8), Color(0xFF2C3441)),
    IMAGE(Color(0xFF98618A), Color(0xFFF5ECF3), Color(0xFFDCB0D0), Color(0xFF402D3B)),
    VIDEO(Color(0xFFBD5B45), Color(0xFFFAECE7), Color(0xFFF1B09A), Color(0xFF452F28)),
    AUDIO(Color(0xFFA64F7C), Color(0xFFF8EAF1), Color(0xFFEAA9CA), Color(0xFF452D3D)),
    SECURITY(Color(0xFF69803A), Color(0xFFF0F3E4), Color(0xFFC2D890), Color(0xFF353E25)),
    HISTORY(Color(0xFF986D3D), Color(0xFFF6EFE4), Color(0xFFDEC099), Color(0xFF3E3529)),
    APPEARANCE(Color(0xFFB25770), Color(0xFFF8EBEF), Color(0xFFECB0C0), Color(0xFF432D37)),
    TOOLS(Color(0xFFB36D32), Color(0xFFFAEFE3), Color(0xFFEBC194), Color(0xFF423426)),
    BACKUP(Color(0xFF5862A9), Color(0xFFECEEFA), Color(0xFFB7BEF1), Color(0xFF2D3248)),
    NETWORK(Color(0xFF21828A), Color(0xFFE4F3F4), Color(0xFF8ED5DA), Color(0xFF203B3E)),
    WARNING(Color(0xFF96640F), Color(0xFFFCF2D9), Color(0xFFE8CE83), Color(0xFF40371F)),
    DANGER(Color(0xFFBA4851), Color(0xFFFBEAED), Color(0xFFF1A1AA), Color(0xFF482B30)),
    SUCCESS(Color(0xFF328048), Color(0xFFE8F5E9), Color(0xFFA2DCA8), Color(0xFF263C2A)),
    FAVORITE(Color(0xFF9A7920), Color(0xFFF9F2DB), Color(0xFFE1CC8C), Color(0xFF3D3624)),
    STORAGE(Color(0xFF6B6E8D), Color(0xFFEFEFF6), Color(0xFFBFC0DD), Color(0xFF323340)),
    READING(Color(0xFF4F7C6D), Color(0xFFE9F3EF), Color(0xFFACD4C5), Color(0xFF2B3A35)),
    AUTOMATION(Color(0xFF7462A0), Color(0xFFF0EDF7), Color(0xFFC9BAE5), Color(0xFF373044)),
}

internal fun resolveKiyoriIconColors(role: KiyoriIconRole, isDark: Boolean): KiyoriSemanticColors =
    if (isDark) KiyoriSemanticColors(role.darkIcon, role.darkContainer)
    else KiyoriSemanticColors(role.lightIcon, role.lightContainer)

/** Filled / Outlined / Rounded / AutoMirrored 的同一图形共享身份；未知的扩展图形交给调用者。 */
internal fun kiyoriIconRole(name: String): KiyoriIconRole? = when (name.substringAfterLast('.')) {
    "FindInPage", "Language", "OpenInBrowser", "Public", "Search",
    "SearchOff", "Web" -> KiyoriIconRole.BROWSER
    "Link", "LinkOff", "QrCode2", "QrCodeScanner", "Share" -> KiyoriIconRole.LINK
    "Badge", "AccountCircle", "AssignmentInd", "Contacts", "Face", "Group",
    "Groups", "People", "Person", "Portrait" -> KiyoriIconRole.ACCOUNT
    "CloudDownload", "Download", "FileDownload", "SaveAlt" -> KiyoriIconRole.DOWNLOAD
    "CloudUpload", "FileUpload", "Upload", "UploadFile" -> KiyoriIconRole.UPLOAD
    "Assistant", "AutoAwesome", "Lightbulb", "Memory", "Psychology",
    "Science", "SmartToy" -> KiyoriIconRole.AI
    "Dashboard", "Extension", "Store" -> KiyoriIconRole.EXTENSION
    "Apps" -> KiyoriIconRole.TOOLS
    "Widgets" -> KiyoriIconRole.NETWORK
    "CreateNewFolder", "DriveFileMove", "Folder", "FolderCopy", "FolderOpen",
    "FolderSpecial", "SnippetFolder", "WorkOutline", "Workspaces" -> KiyoriIconRole.FOLDER
    "Article", "Description", "EventNote", "InsertDriveFile", "LibraryBooks",
    "NoteAdd", "TextFields", "TextSnippet" -> KiyoriIconRole.DOCUMENT
    "Api", "Code", "DataObject", "Difference", "Functions",
    "Html", "Source" -> KiyoriIconRole.CODE
    "Keyboard", "Terminal" -> KiyoriIconRole.TERMINAL
    "AddPhotoAlternate", "BrokenImage", "CameraAlt", "Collections", "Crop",
    "Image", "PhotoCamera", "PhotoLibrary", "Screenshot", "ScreenshotMonitor",
    "Wallpaper" -> KiyoriIconRole.IMAGE
    "PlayCircle", "Slideshow", "VideoFile", "VideoLibrary", "VideoSettings",
    "Videocam" -> KiyoriIconRole.VIDEO
    "AudioFile", "Audiotrack", "Mic", "MicNone", "MicOff",
    "MusicNote", "RecordVoiceOver", "VolumeOff", "VolumeUp" -> KiyoriIconRole.AUDIO
    "AccessibilityNew", "Fingerprint", "Key", "Lock", "LockOpen",
    "Policy", "PrivacyTip", "Security", "Shield", "VpnKey" -> KiyoriIconRole.SECURITY
    "CalendarToday", "DateRange", "History", "HourglassBottom", "HourglassEmpty",
    "SystemUpdate", "PendingActions", "Schedule", "Update" -> KiyoriIconRole.HISTORY
    "AutoFixHigh", "Brightness4", "Brightness6", "BrightnessAuto", "Brush",
    "ColorLens", "DarkMode", "FormatSize", "LightMode", "Palette" -> KiyoriIconRole.APPEARANCE
    "BugReport", "Build", "DriveFileRenameOutline", "Edit", "EditNote",
    "SettingsApplications", "TouchApp", "Tune" -> KiyoriIconRole.TOOLS
    "Archive", "Backup", "FolderZip", "Restore", "Save",
    "SaveAs", "Unarchive" -> KiyoriIconRole.BACKUP
    "Bluetooth", "Cloud", "CloudOff", "CloudQueue", "DesktopWindows",
    "DeviceHub", "Devices", "Dns", "Hub", "NetworkCheck",
    "Radar", "PhoneAndroid", "Router", "Sensors", "SettingsEthernet", "Smartphone",
    "Wifi", "WifiOff" -> KiyoriIconRole.NETWORK
    "FlashOn", "Notifications", "NotificationsActive", "PriorityHigh", "Warning",
    "WarningAmber", "WbSunny", "Whatshot" -> KiyoriIconRole.WARNING
    "Block", "Delete", "DeleteForever", "DeleteOutline", "DeleteSweep",
    "Error", "ErrorOutline", "FolderOff", "PictureAsPdf" -> KiyoriIconRole.DANGER
    "Android", "CheckCircle", "CheckCircleOutline", "PlaylistAddCheck", "RestoreFromTrash",
    "TableChart", "TableView", "ThumbUp" -> KiyoriIconRole.SUCCESS
    "BookmarkAdded", "Bookmarks", "Bookmark", "BookmarkAdd", "BookmarkBorder", "Favorite", "PushPin",
    "Star", "StarOutline" -> KiyoriIconRole.FAVORITE
    "Class", "CreditCard", "Label", "SdCard", "Storage",
    "Tag", "Token" -> KiyoriIconRole.STORAGE
    "AddComment", "Book", "Call", "Chat", "ChatBubble",
    "Comment", "Email", "Forum", "MenuBook", "Message",
    "PermPhoneMsg", "Sms", "Translate" -> KiyoriIconRole.READING
    "AccountTree", "Analytics", "AutoMode", "BarChart", "Loop",
    "Reorder", "Repeat", "Segment", "Speed" -> KiyoriIconRole.AUTOMATION
    "AcUnit", "Add", "AddBox", "AddCircleOutline", "AddToHomeScreen",
    "AppShortcut", "ArrowBack", "ArrowDownward", "ArrowDropDown", "ArrowForward",
    "ArrowUpward", "AttachFile", "BatteryChargingFull", "Cancel", "Check",
    "Checklist", "ChevronLeft", "ChevronRight", "Clear", "Close",
    "ContentCopy", "ContentPaste", "ContentPasteOff", "CropSquare", "Dehaze",
    "Deselect", "DirectionsRun", "Done", "DragHandle", "ExpandLess",
    "ExpandMore", "FiberManualRecord", "FileCopy", "FileOpen", "FlipToBack",
    "FormatListBulleted", "Fullscreen", "FullscreenExit", "Grain", "GridView",
    "Help", "HelpOutline", "Home", "Info", "InstallMobile",
    "KeyboardArrowDown", "KeyboardArrowLeft", "KeyboardArrowRight", "KeyboardArrowUp", "Launch",
    "Layers", "List", "LocationOff", "LocationOn", "Login",
    "ExitToApp", "Logout", "Menu", "Minimize", "MoreHoriz", "MoreVert",
    "NavigateBefore", "NavigateNext", "NewReleases", "OpenInFull", "OpenInNew",
    "Pause", "Phone", "PictureInPictureAlt", "PlayArrow", "RadioButtonUnchecked",
    "Redo", "Refresh", "Remove", "RemoveCircleOutline", "Reply",
    "RestartAlt", "SelectAll", "Send", "Settings", "Sort",
    "Stop", "SubdirectoryArrowRight", "Summarize", "SwapHoriz", "SwapVert",
    "SyncAlt", "ToggleOn", "Undo", "VerticalAlignBottom", "VerticalAlignTop",
    "ViewList", "Visibility", "VisibilityOff", "WaterDrop", "ZoomIn",
    "ZoomOut" -> KiyoriIconRole.NEUTRAL
    else -> null
}
