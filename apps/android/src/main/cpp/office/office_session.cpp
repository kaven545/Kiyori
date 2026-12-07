#include "office_session.h"
#include <sys/stat.h>
#include <cmath>
#include <climits>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <stdexcept>

namespace kiyori::office {
namespace {
constexpr std::size_t maximumPages = 8192;
constexpr std::size_t maximumText = 1024 * 1024;
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
using OwnedText = std::unique_ptr<char, decltype(&std::free)>;
bool formatMatches(int type, const std::string& format) {
    return (type == LOK_DOCTYPE_TEXT && format == "docx") ||
        (type == LOK_DOCTYPE_SPREADSHEET && format == "xlsx") ||
        (type == LOK_DOCTYPE_PRESENTATION && format == "pptx");
}
void validateInvocation(const std::string& command, const std::string& name) {
    const auto prefix = name + "?KiyoriInvocation:string=";
    require(command.compare(0, prefix.size(), prefix) == 0, "Office command invocation identity is missing");
    const auto token = command.substr(prefix.size());
    require(!token.empty() && token.size() <= 64 && token.find_first_not_of("0123456789abcdef-") == std::string::npos,
        "Office command invocation identity is invalid");
}
void validateUtf8(const std::string& text) {
    for (std::size_t index = 0; index < text.size();) {
        const auto first = static_cast<unsigned char>(text[index++]);
        if (first < 128) continue;
        const int length = first >= 0xc2 && first <= 0xdf ? 1 : first >= 0xe0 && first <= 0xef ? 2 :
            first >= 0xf0 && first <= 0xf4 ? 3 : -1;
        require(length > 0 && index + length <= text.size(), "Office text is not UTF-8");
        std::uint32_t point = first & ((1 << (6 - length)) - 1);
        for (int tail = 0; tail < length; ++tail) {
            const auto next = static_cast<unsigned char>(text[index++]);
            require((next & 0xc0) == 0x80, "Office text is not UTF-8");
            point = (point << 6) | (next & 0x3f);
        }
        require(point >= (length == 1 ? 0x80u : length == 2 ? 0x800u : 0x10000u) && point <= 0x10ffff &&
            !(point >= 0xd800 && point <= 0xdfff), "Office text is not canonical UTF-8");
    }
}
}

std::string fileUrl(const std::string& path) {
    require(!path.empty() && path.front() == '/' && path.size() < 4096 &&
        path.find('\0') == std::string::npos, "Office requires an absolute bounded file path");
    std::size_t segment = 1;
    while (segment <= path.size()) {
        const auto end = path.find('/', segment);
        const auto name = path.substr(segment, end == std::string::npos ? end : end - segment);
        require(!name.empty() && name != "." && name != "..", "Office requires normalized path components");
        if (end == std::string::npos) break;
        segment = end + 1;
    }
    validateUtf8(path);
    constexpr char hex[] = "0123456789ABCDEF";
    std::string result = "file://";
    for (unsigned char byte : path) {
        if ((byte >= 'a' && byte <= 'z') || (byte >= 'A' && byte <= 'Z') ||
            (byte >= '0' && byte <= '9') || byte == '/' || byte == '-' || byte == '_' || byte == '.' || byte == '~')
            result += static_cast<char>(byte);
        else { result += '%'; result += hex[byte >> 4]; result += hex[byte & 15]; }
    }
    return result;
}

std::vector<Rectangle> pageRectangles(const std::string& text) {
    require(text.size() <= maximumText, "Office page geometry exceeds budget");
    std::vector<Rectangle> result;
    std::size_t index = 0;
    auto spaces = [&] { while (index < text.size() && text[index] == ' ') ++index; };
    auto number = [&]() {
        spaces();
        require(index < text.size() && text[index] >= '0' && text[index] <= '9', "Invalid office page geometry");
        std::int64_t value = 0;
        while (index < text.size() && text[index] >= '0' && text[index] <= '9') {
            value = value * 10 + text[index++] - '0';
            require(value <= INT_MAX, "Office page coordinate overflow");
        }
        spaces();
        return static_cast<int>(value);
    };
    auto separator = [&](char expected) {
        require(index < text.size() && text[index++] == expected, "Invalid office page separator");
    };
    spaces();
    while (index < text.size()) {
        require(result.size() < maximumPages, "Office page count exceeds budget");
        const int x = number(); separator(',');
        const int y = number(); separator(',');
        const int width = number(); separator(',');
        const int height = number();
        require(width > 0 && height > 0 && static_cast<std::int64_t>(x) + width <= INT_MAX &&
            static_cast<std::int64_t>(y) + height <= INT_MAX, "Invalid office page extent");
        result.push_back({x, y, width, height});
        if (index == text.size()) break;
        separator(';'); spaces();
        require(index < text.size(), "Trailing office page separator");
    }
    return result;
}

Session::Session(LibreOfficeKit* office) : office_(office), thread_(std::this_thread::get_id()) {
    require(office_ && office_->pClass, "Office initialization returned no API");
    const auto* api = office_->pClass;
    // nSize 必须覆盖整个字段，不能只比较字段起点然后读取截断的函数指针。
    require(api->nSize >= offsetof(LibreOfficeKitClass, freeError) + sizeof(api->freeError) &&
        api->documentLoadWithOptions && api->getError && api->freeError, "Office API version is incomplete");
}

Session::~Session() {
    // 必须由专用线程显式 close 后释放；跨线程析构不能擅自调用 LOK。
    if (document_ != nullptr) std::terminate();
}

void Session::checkThread() const { require(thread_ == std::this_thread::get_id(), "Office thread changed"); }
void Session::checkDocument() const { checkThread(); require(document_ != nullptr, "No office document is open"); }
void Session::checkError(const char* operation) {
    char* error = office_->pClass->getError(office_);
    const bool failed = error != nullptr && error[0] != '\0';
    if (error) office_->pClass->freeError(error);
    // 错误正文可能含文档内容和私有路径；向上提供固定操作名，不打印原文或 native 数据。
    require(!failed, operation);
}

void Session::validateDocument(LibreOfficeKitDocument* document) {
    require(document && document->pClass, "Office load returned no document");
    const auto* api = document->pClass;
    // 新增查询位于 paintPartTile 之后；先覆盖 getDataArea 的完整字段，再读取任何新增指针。
    require(api->nSize >= offsetof(LibreOfficeKitDocumentClass, getDataArea) + sizeof(api->getDataArea) &&
        api->destroy && api->saveAs && api->getDocumentType && api->getParts && api->getPart && api->setPart && api->getPartName &&
        api->paintTile && api->getTileMode && api->getDocumentSize && api->initializeForRendering &&
        api->registerCallback && api->getPartPageRectangles && api->getView && api->setView && api->paintPartTile && api->postUnoCommand &&
        api->getCommandValues && api->getDataArea,
        "Office document API version is incomplete");
}

void Session::callback(int type, const char* payload, void* data) noexcept {
    // 回调可能来自 LOK 内部线程，不能调用 JNI、等待工作线程或触碰 Compose。
    auto* session = static_cast<Session*>(data);
    if (type == LOK_CALLBACK_INVALIDATE_TILES || type == LOK_CALLBACK_DOCUMENT_SIZE_CHANGED)
        session->revision_.fetch_add(1);
    if (type >= LOK_CALLBACK_INVALIDATE_VISIBLE_CURSOR && type <= LOK_CALLBACK_CURSOR_VISIBLE) {
        try {
            const auto length = payload ? strnlen(payload, 524289) : 524289;
            std::lock_guard<std::mutex> guard(session->interactionMutex_);
            const auto index = static_cast<std::size_t>(type - LOK_CALLBACK_INVALIDATE_VISIBLE_CURSOR);
            std::size_t total = length;
            for (std::size_t i = 0; i < session->interaction_.size(); ++i) if (i != index) total += session->interaction_[i].size();
            // 元数据也占 JNI/Kotlin 快照预算；端点与布尔字段不应消耗正文大小的空间。
            if (length > (index <= 1 ? 524288u : 4096u) || total > 1048576 - 128) {
                session->interactionLost_.store(true); return;
            }
            session->interaction_[index].assign(payload, length);
            ++session->interactionRevision_;
        } catch (...) { session->interactionLost_.store(true); }
        return;
    }
    if (type != LOK_CALLBACK_UNO_COMMAND_RESULT) return;
    try {
        const auto length = payload ? strnlen(payload, 65537) : 0;
        std::lock_guard<std::mutex> guard(session->resultsMutex_);
        if (length == 0 || length > 65536 || session->commandResults_.size() >= 64 ||
            session->resultBytes_ + length > 262144) {
            session->resultsLost_.store(true);
            return;
        }
        session->commandResults_.emplace_back(payload, length);
        session->resultBytes_ += length;
    } catch (...) {
        // noexcept 回调不能抛入上游；分配失败也必须使消费者得知通知不再完整，禁止猜测成功。
        session->resultsLost_.store(true);
    }
}

void Session::postCommand(const std::string& command, const std::string& arguments) {
    checkDocument();
    // 带内容参数的 InsertText 在固定上游没有返回值，不能由 failure 猜成成功。
    const auto name = command.substr(0, command.find('?'));
    if (name == ".uno:BrowseView") {
        const std::string prefix = "{\"WidthTwips\":{\"type\":\"long\",\"value\":";
        const std::string separator = "},\"HeightTwips\":{\"type\":\"long\",\"value\":";
        const std::string suffix = "}}";
        require(arguments.size() > prefix.size() + separator.size() + suffix.size() && arguments.size() < 180 &&
            arguments.compare(0, prefix.size(), prefix) == 0 && arguments.compare(arguments.size() - suffix.size(), suffix.size(), suffix) == 0,
            "Office browse viewport arguments are invalid");
        const auto offset = arguments.find(separator, prefix.size());
        require(offset != std::string::npos, "Office browse viewport height is missing");
        const auto dimension = [](const std::string& text, int minimum) {
            require(!text.empty() && text.size() <= 5 && text[0] != '0' && text.find_first_not_of("0123456789") == std::string::npos,
                "Office browse viewport dimension is not canonical");
            int value = 0;
            for (char digit : text) value = value * 10 + digit - '0';
            require(value >= minimum && value <= 86400, "Office browse viewport dimension is out of range");
        };
        dimension(arguments.substr(prefix.size(), offset - prefix.size()), 1920);
        dimension(arguments.substr(offset + separator.size(), arguments.size() - suffix.size() - offset - separator.size()), 960);
        dispatchCommand(command, name, arguments);
        return;
    }
    if (name == ".uno:Color" || name == ".uno:CharBackColor" || name == ".uno:FontHeight") {
        const bool height = name == ".uno:FontHeight";
        const auto prefix = height ? std::string("{\"FontHeight.Height\":{\"type\":\"any\",\"value\":{\"type\":\"double\",\"value\":") :
            std::string("{\"") + name.substr(5) + "\":{\"type\":\"long\",\"value\":";
        const std::string suffix = height ? "}}}" : "}}";
        require(arguments.size() > prefix.size() + suffix.size() && arguments.size() < 160 &&
            arguments.compare(0, prefix.size(), prefix) == 0 && arguments.compare(arguments.size() - suffix.size(), suffix.size(), suffix) == 0,
            "Office numeric arguments are invalid");
        const auto number = arguments.substr(prefix.size(), arguments.size() - prefix.size() - suffix.size());
        require(number.find_first_not_of(height ? "0123456789." : "-0123456789") == std::string::npos, "Office numeric value is invalid");
        const auto digits = number[0] == '-' ? number.substr(1) : number;
        require(!digits.empty() && digits.back() != '.' && (digits.size() == 1 || digits[0] != '0' || digits[1] == '.'),
            "Office numeric value is not a JSON number");
        char* end = nullptr;
        const auto value = std::strtod(number.c_str(), &end);
        require(end == number.c_str() + number.size() && std::isfinite(value) && (height ? (value >= 1 && value <= 200 && std::floor(value * 2) == value * 2) :
            (value >= (name == ".uno:CharBackColor" ? -1 : 0) && value <= 16777215 && std::floor(value) == value)), "Office numeric value is out of range");
        dispatchCommand(command, name, arguments);
        return;
    }
    if (name == ".uno:CharFontName") {
        const std::string prefix = "{\"CharFontName.FamilyName\":{\"type\":\"string\",\"value\":\"";
        const std::string suffix = "\"}}";
        require(arguments.size() > prefix.size() + suffix.size() && arguments.size() < 160 &&
            arguments.compare(0, prefix.size(), prefix) == 0 && arguments.compare(arguments.size() - suffix.size(), suffix.size(), suffix) == 0,
            "Office font arguments are invalid");
        const auto font = arguments.substr(prefix.size(), arguments.size() - prefix.size() - suffix.size());
        require(font == "Liberation Sans" || font == "Liberation Serif" || font == "Liberation Mono" || font == "Carlito" || font == "Caladea",
            "Office font family is not bundled");
        dispatchCommand(command, name, arguments);
        return;
    }
    if (name == ".uno:InsertTable") {
        const std::string prefix = "{\"Columns\":{\"type\":\"short\",\"value\":";
        const std::string rowMarker = "},\"Rows\":{\"type\":\"short\",\"value\":";
        const std::string flagMarker = "},\"Flags\":{\"type\":\"long\",\"value\":";
        const std::string suffix = "}}";
        require(arguments.size() < 200 && arguments.compare(0, prefix.size(), prefix) == 0 &&
            arguments.size() > prefix.size() + suffix.size() && arguments.compare(arguments.size() - suffix.size(), suffix.size(), suffix) == 0,
            "Office table arguments are invalid");
        const auto rowOffset = arguments.find(rowMarker, prefix.size());
        require(rowOffset != std::string::npos, "Office table rows are missing");
        const auto flagOffset = arguments.find(flagMarker, rowOffset + rowMarker.size());
        require(flagOffset != std::string::npos, "Office table flags are missing");
        const auto decimal = [](const std::string& text, int maximum) {
            require(!text.empty() && text.size() <= 2 && text[0] != '0' && text.find_first_not_of("0123456789") == std::string::npos,
                "Office table number is not canonical");
            int value = 0;
            for (char digit : text) value = value * 10 + digit - '0';
            require(value >= 1 && value <= maximum, "Office table number is out of range");
            return value;
        };
        decimal(arguments.substr(prefix.size(), rowOffset - prefix.size()), 20);
        decimal(arguments.substr(rowOffset + rowMarker.size(), flagOffset - rowOffset - rowMarker.size()), 50);
        const auto flags = decimal(arguments.substr(flagOffset + flagMarker.size(), arguments.size() - suffix.size() - flagOffset - flagMarker.size()), 11);
        // 固定上游 itabenum.hxx：默认边框 1、允许跨页 8、标题行 2；不接受未定义位。
        require(flags == 9 || flags == 11, "Office table flags are not exposed");
        dispatchCommand(command, name, arguments);
        return;
    }
    if (name == ".uno:StyleApply") {
        const std::string prefix = "{\"Style\":{\"type\":\"string\",\"value\":\"";
        const std::string suffix = "\"},\"FamilyName\":{\"type\":\"string\",\"value\":\"ParagraphStyles\"}}";
        require(arguments.size() > prefix.size() + suffix.size() && arguments.size() < 256 &&
            arguments.compare(0, prefix.size(), prefix) == 0 && arguments.compare(arguments.size() - suffix.size(), suffix.size(), suffix) == 0,
            "Office style arguments are invalid");
        const auto style = arguments.substr(prefix.size(), arguments.size() - prefix.size() - suffix.size());
        require(style == "Title" || style == "Subtitle" || style == "Heading 1" || style == "Heading 2" ||
            style == "Heading 3" || style == "Heading 4" || style == "Quotations" || style == "Text body" ||
            style == "Standard", "Office paragraph style is not exposed");
        dispatchCommand(command, name, arguments);
        return;
    }
    if (name == ".uno:SetHyperlink") {
        const std::string prefix = "{\"Hyperlink.Text\":{\"type\":\"string\",\"value\":\"";
        const std::string middle = "\"},\"Hyperlink.URL\":{\"type\":\"string\",\"value\":\"";
        const std::string suffix = "\"}}";
        require(arguments.size() > prefix.size() + middle.size() + suffix.size() && arguments.size() <= 16384 &&
            arguments.compare(0, prefix.size(), prefix) == 0 && arguments.compare(arguments.size() - suffix.size(), suffix.size(), suffix) == 0,
            "Office hyperlink arguments are invalid");
        const auto split = arguments.find(middle, prefix.size());
        require(split != std::string::npos, "Office hyperlink URL is missing");
        const auto text = arguments.substr(prefix.size(), split - prefix.size());
        const auto url = arguments.substr(split + middle.size(), arguments.size() - suffix.size() - split - middle.size());
        require(!text.empty() && text.size() <= 4096 && !url.empty() && url.size() <= 4096, "Office hyperlink field length is invalid");
        const auto checkJsonString = [](const std::string& field) {
            validateUtf8(field);
            for (std::size_t i = 0; i < field.size(); ++i) {
                const auto value = static_cast<unsigned char>(field[i]);
                require(value >= 32 && value != '"', "Office hyperlink JSON is invalid");
                if (value != '\\') continue;
                require(++i < field.size(), "Office hyperlink escape is incomplete");
                if (field[i] == 'u') {
                    require(i + 4 < field.size(), "Office hyperlink Unicode escape is incomplete");
                    const auto code = field.substr(i + 1, 4);
                    require(code.find_first_not_of("0123456789abcdefABCDEF") == std::string::npos && code != "0000" &&
                        code[0] != 'd' && code[0] != 'D', "Office hyperlink Unicode escape is invalid");
                    i += 4;
                } else require(std::string("\"\\/bfnrt").find(field[i]) != std::string::npos, "Office hyperlink escape is invalid");
            }
        };
        checkJsonString(text);
        checkJsonString(url);
        require((url.compare(0, 8, "https://") == 0 || url.compare(0, 7, "http://") == 0) &&
            url.find(' ') == std::string::npos && url.find('\\') == std::string::npos,
            "Office hyperlink requires an HTTP(S) URL");
        dispatchCommand(command, name, arguments);
        return;
    }
    if (name == ".uno:InsertAnnotation") {
        const std::string prefix = "{\"Text\":{\"type\":\"string\",\"value\":\"";
        const std::string suffix = "\"}}";
        require(arguments.size() > prefix.size() + suffix.size() && arguments.size() <= 65536 &&
            arguments.compare(0, prefix.size(), prefix) == 0 && arguments.compare(arguments.size() - suffix.size(), suffix.size(), suffix) == 0,
            "Office annotation arguments are invalid");
        const auto text = arguments.substr(prefix.size(), arguments.size() - prefix.size() - suffix.size());
        validateUtf8(text);
        for (std::size_t i = 0; i < text.size(); ++i) {
            const auto value = static_cast<unsigned char>(text[i]);
            require(value >= 32 && value != '"', "Office annotation JSON is invalid");
            if (value != '\\') continue;
            require(++i < text.size(), "Office annotation escape is incomplete");
            if (text[i] == 'u') {
                require(i + 4 < text.size(), "Office annotation Unicode escape is incomplete");
                const auto code = text.substr(i + 1, 4);
                require(code.find_first_not_of("0123456789abcdefABCDEF") == std::string::npos && code != "0000" &&
                    code[0] != 'd' && code[0] != 'D', "Office annotation Unicode escape is invalid");
                i += 4;
            } else require(std::string("\"\\/bfnrt").find(text[i]) != std::string::npos, "Office annotation escape is invalid");
        }
        dispatchCommand(command, name, arguments);
        return;
    }
    if (name == ".uno:InsertGraphic") {
        const std::string prefix = "{\"FileName\":{\"type\":\"string\",\"value\":\"file://";
        const std::string suffix = "\"}}";
        require(arguments.size() > prefix.size() + suffix.size() && arguments.size() < 4200 &&
            arguments.compare(0, prefix.size(), prefix) == 0 &&
            arguments.compare(arguments.size() - suffix.size(), suffix.size(), suffix) == 0,
            "Office image arguments are invalid");
        const auto path = arguments.substr(prefix.size(), arguments.size() - prefix.size() - suffix.size());
        fileUrl(path);
        require(path.find_first_not_of("/ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.-") == std::string::npos,
            "Office image path is invalid");
        const std::string marker = "/document_workbench/office-inputs/";
        const auto boundary = path.find(marker);
        require(boundary != std::string::npos, "Office image is outside private inputs");
        const auto filename = path.substr(boundary + marker.size());
        require((filename.size() == 40 || filename.size() == 41) &&
            filename.substr(0, 36).find_first_not_of("0123456789abcdef-") == std::string::npos &&
            (filename.substr(36) == ".png" || filename.substr(36) == ".jpg" || filename.substr(36) == ".webp"),
            "Office image filename is invalid");
        struct stat status{};
        require(lstat(path.c_str(), &status) == 0 && S_ISREG(status.st_mode) && status.st_size > 0 && status.st_size <= 24 * 1024 * 1024,
            "Office image input is unavailable or exceeds budget");
        dispatchCommand(command, name, arguments);
        return;
    }
    require(arguments == "{}", "Office reviewed commands do not accept arguments");
    const bool allowed = name == ".uno:Bold" || name == ".uno:Italic" ||
        name == ".uno:Underline" || name == ".uno:Undo" || name == ".uno:Redo" || name == ".uno:SelectAll" ||
        name == ".uno:Strikeout" || name == ".uno:SuperScript" || name == ".uno:SubScript" ||
        name == ".uno:LeftPara" || name == ".uno:CenterPara" || name == ".uno:RightPara" || name == ".uno:JustifyPara" ||
        name == ".uno:DefaultBullet" || name == ".uno:DefaultNumbering" ||
        name == ".uno:IncrementIndent" || name == ".uno:DecrementIndent" ||
        name == ".uno:SpacePara1" || name == ".uno:SpacePara15" || name == ".uno:SpacePara2" ||
        name == ".uno:Grow" || name == ".uno:Shrink" || name == ".uno:SwBackspace" ||
        name == ".uno:Delete" || name == ".uno:InsertPagebreak" || name == ".uno:InsertLinebreak" ||
        name == ".uno:InsertColumnBreak" || name == ".uno:ResetAttributes" || name == ".uno:PrintLayout" ||
        name == ".uno:InsertFootnote" || name == ".uno:InsertEndnote" || name == ".uno:InsertDateField" ||
        name == ".uno:InsertTimeField" || name == ".uno:InsertPageNumberField" || name == ".uno:InsertPageCountField";
    require(allowed, "Office command is not exposed for this document");
    dispatchCommand(command, name);
}

void Session::commitText(const std::string& command, const std::string& text) {
    checkDocument();
    validateInvocation(command, ".uno:Paste");
    require(document_->pClass->getDocumentType(document_) == LOK_DOCTYPE_TEXT,
        "Office text commit is not exposed for this document");
    require(!text.empty() && text.size() <= 65536 && text.find('\0') == std::string::npos,
        "Office committed text is invalid");
    validateUtf8(text);
    require(LIBREOFFICEKIT_DOCUMENT_HAS(document_, setClipboard) && document_->pClass->setClipboard,
        "Office text clipboard API is unavailable");
    require(!resultsLost_.load(), "Office command notifications are incomplete");
    // 当前 view 的 LOKClipboard，不触碰 Android 系统剪贴板。仅设置内容不算编辑完成。
    const char* mime = "text/plain;charset=utf-8";
    const char* data = text.data();
    const std::size_t size = text.size();
    require(document_->pClass->setClipboard(document_, 1, &mime, &size, &data) != 0,
        "Office text clipboard rejected the content");
    checkError("Office text clipboard preparation failed");
    // 无内容参数的 Paste 走 SfxRequest::IsDone；有参数的 InsertText 与 doc_paste(bool)
    // 不能提供同等完成证据。真正的完成仍由带身份的 UNO_RESULT 返回，而非此函数返回。
    dispatchCommand(command, ".uno:Paste");
}

void Session::dispatchCommand(const std::string& command, const std::string& name, const std::string& arguments) {
    validateInvocation(command, name);
    require(document_->pClass->getDocumentType(document_) == LOK_DOCTYPE_TEXT,
        "Office command is not exposed for this document");
    require(!resultsLost_.load(), "Office command notifications are incomplete");
    document_->pClass->postUnoCommand(document_, command.c_str(), arguments.c_str(), true);
    checkError("Office command submission failed; outcome is unknown");
}

std::vector<std::string> Session::takeCommandResults() {
    checkDocument();
    std::lock_guard<std::mutex> guard(resultsMutex_);
    require(!resultsLost_.load(), "Office command notifications are incomplete");
    std::vector<std::string> results;
    results.reserve(commandResults_.size());
    while (!commandResults_.empty()) {
        results.push_back(std::move(commandResults_.front()));
        commandResults_.pop_front();
    }
    resultBytes_ = 0;
    return results;
}

void Session::selectText(int type, int x, int y) {
    checkDocument();
    require(document_->pClass->getDocumentType(document_) == LOK_DOCTYPE_TEXT && document_->pClass->setTextSelection,
        "Office text selection is not supported");
    require(type >= LOK_SETTEXTSELECTION_START && type <= LOK_SETTEXTSELECTION_RESET,
        "Office text selection edge is invalid");
    const auto revision = revision_.load();
    const auto geometry = describe();
    require(revision == revision_.load(), "Office text selection geometry changed");
    require(x >= 0 && y >= 0 && x < geometry.widthTwips && y < geometry.heightTwips,
        "Office text selection is outside the document");
    require(!interactionLost_.load(), "Office interaction notifications are incomplete");
    document_->pClass->setTextSelection(document_, type, x, y);
    checkError("Office text selection failed");
}

std::vector<std::string> Session::interaction() {
    checkDocument();
    const auto view = document_->pClass->getView(document_);
    checkError("Office view query failed");
    require(view >= 0, "Office view identity is invalid");
    std::lock_guard<std::mutex> guard(interactionMutex_);
    require(!interactionLost_.load(), "Office interaction notifications are incomplete");
    std::vector<std::string> result{std::to_string(interactionRevision_), std::to_string(view)};
    result.insert(result.end(), interaction_.begin(), interaction_.end());
    return result;
}

Description Session::open(const std::string& path, int expectedType) {
    checkThread();
    require(document_ == nullptr, "Close the previous office document before loading");
    require(expectedType >= LOK_DOCTYPE_TEXT && expectedType <= LOK_DOCTYPE_PRESENTATION, "Unsupported office source type");
    const auto url = fileUrl(path);
    auto* loaded = office_->pClass->documentLoadWithOptions(office_, url.c_str(),
        "EnableMacrosExecution=false,MacroSecurityLevel=3,ReadOnly=false");
    require(loaded != nullptr, "Office could not load the working copy");
    // 即使后续元数据校验失败，也保留句柄供明确 close，工作副本不可提前删除。
    document_ = loaded;
    sourceUrl_ = url;
    validateDocument(document_);
    document_->pClass->registerCallback(document_, callback, this);
    document_->pClass->initializeForRendering(document_, document_->pClass->getDocumentType(document_) == LOK_DOCTYPE_TEXT
        ? "{\".uno:KiyoriControlledLayout\":{\"type\":\"boolean\",\"value\":true}}" : "{}");
    checkError("Office rendering initialization failed");
    auto result = describe();
    require(result.type == expectedType, "Office loaded a different document format");
    return result;
}

Description Session::describe(LibreOfficeKitDocument* document) {
    auto* api = document->pClass;
    const int type = api->getDocumentType(document);
    require(type >= LOK_DOCTYPE_TEXT && type <= LOK_DOCTYPE_DRAWING, "Unknown office document type");
    const int parts = api->getParts(document);
    require(parts > 0 && parts <= static_cast<int>(maximumPages), "Invalid office part count");
    const int part = api->getPart(document);
    require(part >= 0 && part < parts, "Invalid office current part");
    long width = 0, height = 0;
    api->getDocumentSize(document, &width, &height);
    checkError("Office document size query failed");
    require(width > 0 && height > 0 && width <= INT_MAX && height <= INT_MAX, "Invalid office document extent");
    Description result{type, parts, part, static_cast<int>(width), static_cast<int>(height), -1, {}};
    if (type == LOK_DOCTYPE_TEXT) {
        OwnedText rectangles(api->getPartPageRectangles(document), std::free);
        checkError("Office page geometry query failed");
        require(rectangles != nullptr, "Missing office page geometry");
        const auto length = strnlen(rectangles.get(), maximumText + 1);
        require(length <= maximumText, "Office page geometry exceeds budget");
        result.pages = pageRectangles(std::string(rectangles.get(), length));
        require(!result.pages.empty(), "Writer has no page geometry");
        result.pageCount = static_cast<int>(result.pages.size());
    } else if (type == LOK_DOCTYPE_PRESENTATION || type == LOK_DOCTYPE_DRAWING) result.pageCount = parts;
    return result;
}

Description Session::describe() { checkDocument(); return describe(document_); }

Description Session::setPart(int part) {
    checkDocument();
    const auto type = document_->pClass->getDocumentType(document_);
    // Writer 的 part 数是物理页框数，但正文只有一个坐标系；切换页码不能改变活动画布。
    require(type != LOK_DOCTYPE_TEXT, "Writer pages do not expose switchable parts");
    const int count = document_->pClass->getParts(document_);
    require(part >= 0 && part < count, "Office part is out of range");
    document_->pClass->setPart(document_, part);
    checkError("Office part switch failed");
    auto result = describe();
    require(result.currentPart == part, "Office did not select the requested part");
    return result;
}

std::vector<std::string> Session::partNames() {
    checkDocument();
    require(document_->pClass->getDocumentType(document_) != LOK_DOCTYPE_TEXT, "Writer has no named parts");
    const int count = document_->pClass->getParts(document_);
    require(count > 0 && count <= static_cast<int>(maximumPages), "Invalid office part count");
    std::vector<std::string> names;
    std::size_t total = 0;
    for (int index = 0; index < count; ++index) {
        OwnedText text(document_->pClass->getPartName(document_, index), std::free);
        checkError("Office part name query failed");
        require(text != nullptr, "Missing office part name");
        const auto length = strnlen(text.get(), 4097);
        total += length;
        require(length <= 4096 && total <= maximumText, "Office part names exceed budget");
        names.emplace_back(text.get(), length);
    }
    return names;
}

std::vector<std::string> Session::sheetGeometry() {
    checkDocument();
    const auto* api = document_->pClass;
    require(api->getDocumentType(document_) == LOK_DOCTYPE_SPREADSHEET, "Sheet geometry requires Calc");
    const int part = api->getPart(document_);
    require(part >= 0 && part < api->getParts(document_), "Sheet geometry part is invalid");
    long column = -1, row = -1;
    api->getDataArea(document_, part, &column, &row);
    checkError("Office used range query failed");
    require(column >= 0 && column < 16384 && row >= 0 && row < 1048576, "Office used range is invalid");
    // 只读查询，不派发 UNO 编辑命令；尺寸包含隐藏/筛除状态，不能以默认行高列宽估算位置。
    OwnedText json(api->getCommandValues(document_,
        ".uno:SheetGeometryData?columns=true&rows=true&sizes=true&hidden=true&filtered=true"), &std::free);
    checkError("Office sheet geometry query failed");
    require(json != nullptr, "Office sheet geometry is unavailable");
    const auto length = strnlen(json.get(), 4 * maximumText + 1);
    require(length > 0 && length <= 4 * maximumText - 64, "Office sheet geometry exceeds budget");
    require(api->getPart(document_) == part, "Office sheet changed during geometry query");
    return {std::to_string(part), std::to_string(column), std::to_string(row), std::string(json.get(), length)};
}

Tile Session::paint(const TileSpec& spec) {
    checkDocument();
    require(spec.part >= 0 && spec.part < document_->pClass->getParts(document_), "Office tile part is invalid");
    require(spec.left >= 0 && spec.top >= 0 && spec.width > 0 && spec.height > 0 &&
        static_cast<std::int64_t>(spec.left) + spec.width <= INT_MAX &&
        static_cast<std::int64_t>(spec.top) + spec.height <= INT_MAX, "Office tile coordinates overflow");
    require(spec.pixelsWide > 0 && spec.pixelsWide <= 2048 && spec.pixelsHigh > 0 && spec.pixelsHigh <= 2048,
        "Office tile exceeds pixel budget");
    auto* api = document_->pClass;
    const auto revision = revision_.load();
    const int mode = api->getTileMode(document_);
    require(mode == LOK_TILEMODE_RGBA || mode == LOK_TILEMODE_BGRA, "Unknown office pixel format");
    Tile result{mode, revision, std::vector<unsigned char>(static_cast<std::size_t>(spec.pixelsWide) * spec.pixelsHigh * 4)};
    // 专用绘制接口在内部保留活动 part/view，不能用 setPart 导致选区、光标和失效状态随预览跳动。
    api->paintPartTile(document_, result.pixels.data(), spec.part, 0, spec.pixelsWide, spec.pixelsHigh,
        spec.left, spec.top, spec.width, spec.height);
    checkError("Office tile rendering failed");
    return result;
}

bool Session::save(const std::string& path, const std::string& format) {
    checkDocument();
    require(formatMatches(document_->pClass->getDocumentType(document_), format), "Office save format mismatch");
    const auto url = fileUrl(path);
    require(url != sourceUrl_, "Office cannot overwrite its working input");
    // 不传 TakeOwnership；原生成功只是后端返回，外部交付必须经过现有文件事务校验。
    return document_->pClass->saveAs(document_, url.c_str(), format.c_str(), nullptr) != 0;
}

Description Session::inspect(const std::string& path, int expectedType) {
    checkDocument();
    const auto url = fileUrl(path);
    require(url != sourceUrl_, "Inspect requires a separate sealed output");
    const int view = document_->pClass->getView(document_);
    require(view >= 0, "Active office view is unavailable");
    LibreOfficeKitDocument* inspected = nullptr;
    auto cleanup = [&] {
        if (inspected) {
            auto* api = inspected->pClass;
            require(api && api->nSize >= offsetof(LibreOfficeKitDocumentClass, destroy) + sizeof(api->destroy) && api->destroy,
                "Cannot release inspected office document");
            api->destroy(inspected);
            inspected = nullptr;
        }
        document_->pClass->setView(document_, view);
    };
    try {
        inspected = office_->pClass->documentLoadWithOptions(office_, url.c_str(),
            "EnableMacrosExecution=false,MacroSecurityLevel=3,ReadOnly=true");
        validateDocument(inspected);
        inspected->pClass->initializeForRendering(inspected, inspected->pClass->getDocumentType(inspected) == LOK_DOCTYPE_TEXT
            ? "{\".uno:KiyoriControlledLayout\":{\"type\":\"boolean\",\"value\":true}}" : "{}");
        checkError("Office output rendering initialization failed");
        auto result = describe(inspected);
        require(result.type == expectedType, "Office output has a different format");
        cleanup();
        checkError("Office active view restore failed");
        return result;
    } catch (...) {
        cleanup();
        throw;
    }
}

void Session::close() {
    checkThread();
    if (!document_) return;
    auto* api = document_->pClass;
    require(api && api->nSize >= offsetof(LibreOfficeKitDocumentClass, destroy) + sizeof(api->destroy) && api->destroy,
        "Office document cannot be released");
    if (api->nSize >= offsetof(LibreOfficeKitDocumentClass, registerCallback) + sizeof(api->registerCallback) && api->registerCallback)
        api->registerCallback(document_, nullptr, nullptr);
    api->destroy(document_);
    document_ = nullptr;
    sourceUrl_.clear();
    std::lock_guard<std::mutex> guard(resultsMutex_);
    commandResults_.clear();
    resultBytes_ = 0;
    resultsLost_.store(false);
    std::lock_guard<std::mutex> interactionGuard(interactionMutex_);
    interaction_ = {{"", "", "", "", "true"}};
    interactionRevision_ = 0;
    interactionLost_.store(false);
}
}
