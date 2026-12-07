#include "office_session.h"
#include <climits>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <future>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <stdexcept>

using namespace kiyori::office;
namespace {
int assertions = 0;
void expect(bool condition) {
    ++assertions;
    if (!condition) throw std::runtime_error("Native office assertion failed: " + std::to_string(assertions));
}
template<class Action> void rejected(Action action) {
    bool failed = false;
    try { action(); } catch (const std::runtime_error&) { failed = true; }
    expect(failed);
}
struct Document {
    LibreOfficeKitDocument base;
    int type;
    int view;
    int part = 0;
    LibreOfficeKitCallback callback = nullptr;
    void* callbackData = nullptr;
};
struct Runtime {
    LibreOfficeKitClass api{};
    LibreOfficeKit office{&api};
    LibreOfficeKitDocumentClass docApi{};
    int nextType = LOK_DOCTYPE_TEXT;
    int nextView = 10;
    int currentView = -1;
    int live = 0;
    int paints = 0;
    int saved = 0;
    int freeErrors = 0;
    int lastPaintPart = -1;
    int selectedPart = 0;
    int tileMode = LOK_TILEMODE_BGRA;
    bool failLoad = false;
    bool failPaint = false;
    bool saveSuccess = true;
    bool badSize = false;
    bool ignorePartSwitch = false;
    long usedColumn = 12;
    long usedRow = 30;
    bool failSheetGeometry = false;
    std::string error;
    std::string lastUrl;
    std::string lastOptions;
    std::string lastFormat;
    std::string lastCommand;
    std::string lastArguments;
    std::string clipboardText;
    bool clipboardSuccess = true;
    std::string rectangles = "0, 0, 12000, 18000; 0, 19000, 12000, 18000";
    Document* active = nullptr;
};
Runtime* runtime;
Document* doc(LibreOfficeKitDocument* p) { return reinterpret_cast<Document*>(p); }
int parts(LibreOfficeKitDocument* p) { return doc(p)->type == LOK_DOCTYPE_TEXT ? 1 : 3; }
void setup(Runtime& state) {
    runtime = &state;
    state.api.nSize = sizeof(state.api);
    state.api.getError = [](LibreOfficeKit*) { return strdup(runtime->error.c_str()); };
    state.api.freeError = [](char* p) { ++runtime->freeErrors; free(p); };
    state.api.documentLoadWithOptions = [](LibreOfficeKit*, const char* url, const char* options) -> LibreOfficeKitDocument* {
        runtime->lastUrl = url; runtime->lastOptions = options;
        runtime->error.clear();
        if (runtime->failLoad) return nullptr;
        auto* loaded = new Document{{&runtime->docApi}, runtime->nextType, runtime->nextView++};
        runtime->currentView = loaded->view;
        if (!runtime->active) runtime->active = loaded;
        ++runtime->live;
        return &loaded->base;
    };
    auto& api = state.docApi;
    api.nSize = sizeof(api);
    api.destroy = [](LibreOfficeKitDocument* p) {
        expect(doc(p)->callback == nullptr);
        if (runtime->active == doc(p)) runtime->active = nullptr;
        --runtime->live; delete doc(p);
    };
    api.saveAs = [](LibreOfficeKitDocument*, const char* url, const char* format, const char* options) {
        expect(options == nullptr);
        ++runtime->saved; runtime->lastUrl = url; runtime->lastFormat = format;
        return runtime->saveSuccess ? 1 : 0;
    };
    api.getDocumentType = [](LibreOfficeKitDocument* p) { return doc(p)->type; };
    api.getParts = parts;
    api.postUnoCommand = [](LibreOfficeKitDocument* p, const char* command, const char* arguments, bool notify) {
        expect(notify);
        runtime->error.clear(); runtime->lastCommand = command; runtime->lastArguments = arguments;
        const auto payload = std::string("{\"commandName\":\"") + command + "\",\"success\":true}";
        doc(p)->callback(LOK_CALLBACK_UNO_COMMAND_RESULT, payload.c_str(), doc(p)->callbackData);
    };
    api.setClipboard = [](LibreOfficeKitDocument*, size_t count, const char** types, const size_t* sizes, const char** data) {
        expect(count == 1 && std::string(types[0]) == "text/plain;charset=utf-8");
        runtime->clipboardText.assign(data[0], sizes[0]);
        return runtime->clipboardSuccess ? 1 : 0;
    };
    api.setTextSelection = [](LibreOfficeKitDocument* p, int type, int x, int y) {
        expect(type >= 0 && type <= 2 && x == 100 && y == 200);
        runtime->error.clear();
        doc(p)->callback(LOK_CALLBACK_INVALIDATE_VISIBLE_CURSOR, "100, 200, 0, 240", doc(p)->callbackData);
    };
    api.getDataArea = [](LibreOfficeKitDocument* p, long part, long* column, long* row) {
        expect(part == doc(p)->part); *column = runtime->usedColumn; *row = runtime->usedRow;
        runtime->error.clear();
    };
    api.getCommandValues = [](LibreOfficeKitDocument*, const char* command) -> char* {
        expect(std::string(command) == ".uno:SheetGeometryData?columns=true&rows=true&sizes=true&hidden=true&filtered=true");
        return runtime->failSheetGeometry ? nullptr : strdup("{\"commandName\":\".uno:SheetGeometryData\"}");
    };
    api.getPartName = [](LibreOfficeKitDocument*, int part) { return strdup((std::string("工作表😀") + std::to_string(part)).c_str()); };
    api.getPart = [](LibreOfficeKitDocument* p) { return doc(p)->part; };
    api.setPart = [](LibreOfficeKitDocument* p, int part) {
        if (!runtime->ignorePartSwitch) { doc(p)->part = part; runtime->selectedPart = part; }
    };
    api.getPartPageRectangles = [](LibreOfficeKitDocument*) { return strdup(runtime->rectangles.c_str()); };
    api.getDocumentSize = [](LibreOfficeKitDocument*, long* width, long* height) {
        runtime->error.clear(); *width = runtime->badSize ? -1 : 12000; *height = 37000;
    };
    api.initializeForRendering = [](LibreOfficeKitDocument* p, const char* options) {
        expect(std::string(options) == (doc(p)->type == LOK_DOCTYPE_TEXT
            ? "{\".uno:KiyoriControlledLayout\":{\"type\":\"boolean\",\"value\":true}}" : "{}"));
        if (doc(p)->callback) doc(p)->callback(LOK_CALLBACK_INVALIDATE_TILES, "EMPTY", doc(p)->callbackData);
    };
    api.registerCallback = [](LibreOfficeKitDocument* p, LibreOfficeKitCallback cb, void* data) {
        doc(p)->callback = cb; doc(p)->callbackData = data;
    };
    api.paintTile = [](LibreOfficeKitDocument*, unsigned char*, int, int, int, int, int, int) {
        throw std::runtime_error("Use the part-preserving API");
    };
    api.paintPartTile = [](LibreOfficeKitDocument* p, unsigned char* buffer, int part, int mode,
                          int w, int h, int x, int y, int tw, int th) {
        expect(mode == 0 && x == 5 && y == 7 && tw == 100 && th == 200);
        expect(part < parts(p));
        ++runtime->paints; runtime->lastPaintPart = part;
        std::memset(buffer, 0x5a, static_cast<std::size_t>(w) * h * 4);
        runtime->error = runtime->failPaint ? "private content must not escape" : "";
    };
    api.getTileMode = [](LibreOfficeKitDocument*) { runtime->error.clear(); return runtime->tileMode; };
    api.getView = [](LibreOfficeKitDocument* p) { return doc(p)->view; };
    api.setView = [](LibreOfficeKitDocument*, int view) { runtime->currentView = view; runtime->error.clear(); };
}
}

int main() {
    try {
        expect(fileUrl("/tmp/中文😀 #%.docx") == "file:///tmp/%E4%B8%AD%E6%96%87%F0%9F%98%80%20%23%25.docx");
        rejected([] { fileUrl("relative"); });
        for (const auto& invalid : {"/a/../b", "/a/.", "/a//b", "/a/", "/\xc0\x80", "/\xed\xa0\x80", "/\xf4\x90\x80\x80"})
            rejected([&] { fileUrl(invalid); });
        rejected([] { fileUrl(std::string("/tmp/ab\0cd", 10)); });
        rejected([] { fileUrl("/" + std::string(4096, 'a')); });
        expect(pageRectangles(" 0, 1, 2, 3; 4,5,6,7 ").size() == 2);
        for (const auto& invalid : {"-1,0,1,1", "0,0,0,1", "0,0,1,1;", "0,0,1", "0,0,1,1x",
                                   "2147483647,0,1,1", "99999999999999999,0,1,1"})
            rejected([&] { pageRectangles(invalid); });
        rejected([] { pageRectangles(std::string(1024 * 1024 + 1, ' ')); });
        rejected([] { std::string pages; for (int index = 0; index < 8193; ++index) pages += "0,0,1,1;"; pageRectangles(pages); });
        Runtime state; setup(state);
        {
            Session session(&state.office);
            auto description = session.open("/input.docx", LOK_DOCTYPE_TEXT);
            expect(description.parts == 1 && description.pageCount == 2 && description.pages.size() == 2);
            expect(description.widthTwips == 12000 && session.revision() == 1);
            expect(state.lastOptions.find("ReadOnly=false") != std::string::npos);
            rejected([&] { session.setPart(0); });
            session.commitText(".uno:Paste?KiyoriInvocation:string=123-abc", "中文😀\n文字");
            expect(state.clipboardText == "中文😀\n文字" && state.lastArguments == "{}");
            expect(session.takeCommandResults().size() == 1);
            state.clipboardText.clear();
            rejected([&] { session.commitText(".uno:Bold?KiyoriInvocation:string=abc", "text"); });
            rejected([&] { session.commitText(".uno:Paste?KiyoriInvocation:string=abc", "\xed\xa0\x80"); });
            expect(state.clipboardText.empty());
            rejected([&] { session.commitText(".uno:Paste?KiyoriInvocation:string=abc", ""); });
            rejected([&] { session.commitText(".uno:Paste?KiyoriInvocation:string=abc", std::string(65537, 'a')); });
            rejected([&] { session.postCommand(".uno:InsertText?KiyoriInvocation:string=abc", "{}"); });
            rejected([&] { session.postCommand(".uno:Paste?KiyoriInvocation:string=abc", "{}"); });
            state.lastCommand.clear(); state.clipboardSuccess = false;
            rejected([&] { session.commitText(".uno:Paste?KiyoriInvocation:string=abc", "text"); });
            expect(state.lastCommand.empty()); state.clipboardSuccess = true;
            rejected([&] { session.partNames(); });
            session.postCommand(".uno:Bold?KiyoriInvocation:string=abc-123", "{}");
            expect(state.lastCommand == ".uno:Bold?KiyoriInvocation:string=abc-123" && state.lastArguments == "{}");
            const auto commandResults = session.takeCommandResults();
            expect(commandResults.size() == 1 && commandResults[0].find("abc-123") != std::string::npos);
            expect(session.takeCommandResults().empty());
            for (const char* name : {"Strikeout", "SuperScript", "SubScript", "LeftPara", "CenterPara", "RightPara", "JustifyPara",
                    "DefaultBullet", "DefaultNumbering", "IncrementIndent", "DecrementIndent", "SpacePara1", "SpacePara15",
                    "SpacePara2", "Grow", "Shrink", "SwBackspace", "Delete", "InsertPagebreak", "InsertLinebreak",
                    "InsertColumnBreak", "ResetAttributes", "PrintLayout",
                    "InsertFootnote", "InsertEndnote", "InsertDateField", "InsertTimeField", "InsertPageNumberField", "InsertPageCountField"}) {
                const auto command = std::string(".uno:") + name + "?KiyoriInvocation:string=abc-123";
                session.postCommand(command, "{}");
                expect(state.lastCommand == command && state.lastArguments == "{}");
                expect(session.takeCommandResults().size() == 1);
                rejected([&] { session.postCommand(command, "{\"Value\":1}"); });
            }
            char imageRoot[] = "/tmp/kiyori-office-image-XXXXXX";
            expect(mkdtemp(imageRoot) != nullptr);
            const auto imageDirectory = std::filesystem::path(imageRoot) / "document_workbench/office-inputs";
            std::filesystem::create_directories(imageDirectory);
            const auto imagePath = imageDirectory / "12345678-abcd-abcd-abcd-123456789abc.png";
            { std::ofstream image(imagePath); image << "test image input"; }
            const auto imageArguments = std::string("{\"FileName\":{\"type\":\"string\",\"value\":\"file://") + imagePath.string() + "\"}}";
            session.postCommand(".uno:InsertGraphic?KiyoriInvocation:string=abc", imageArguments);
            expect(state.lastArguments == imageArguments && session.takeCommandResults().size() == 1);
            rejected([&] { session.postCommand(".uno:InsertGraphic?KiyoriInvocation:string=abc", "{}"); });
            rejected([&] { session.postCommand(".uno:InsertGraphic?KiyoriInvocation:string=abc", "{\"FileName\":{\"type\":\"string\",\"value\":\"https://example.com/a.png\"}}"); });
            std::filesystem::remove_all(imageRoot);
            rejected([&] { session.postCommand(".uno:InsertGraphic?KiyoriInvocation:string=abc", imageArguments); });
            for (const auto& entry : std::vector<std::pair<std::string, std::string>>{
                    {"BrowseView", "{\"WidthTwips\":{\"type\":\"long\",\"value\":5400},\"HeightTwips\":{\"type\":\"long\",\"value\":10800}}"},
                    {"CharFontName", "{\"CharFontName.FamilyName\":{\"type\":\"string\",\"value\":\"Carlito\"}}"},
                    {"InsertTable", "{\"Columns\":{\"type\":\"short\",\"value\":20},\"Rows\":{\"type\":\"short\",\"value\":50},\"Flags\":{\"type\":\"long\",\"value\":11}}"},
                    {"Color", "{\"Color\":{\"type\":\"long\",\"value\":16711680}}"},
                    {"CharBackColor", "{\"CharBackColor\":{\"type\":\"long\",\"value\":-1}}"},
                    {"FontHeight", "{\"FontHeight.Height\":{\"type\":\"any\",\"value\":{\"type\":\"double\",\"value\":12.5}}}"},
                    {"StyleApply", "{\"Style\":{\"type\":\"string\",\"value\":\"Heading 1\"},\"FamilyName\":{\"type\":\"string\",\"value\":\"ParagraphStyles\"}}"},
                    {"StyleApply", "{\"Style\":{\"type\":\"string\",\"value\":\"Quotations\"},\"FamilyName\":{\"type\":\"string\",\"value\":\"ParagraphStyles\"}}"},
                    {"SetHyperlink", "{\"Hyperlink.Text\":{\"type\":\"string\",\"value\":\"Kiyori 官网\"},\"Hyperlink.URL\":{\"type\":\"string\",\"value\":\"https://example.com/docs\"}}"},
                    {"InsertAnnotation", "{\"Text\":{\"type\":\"string\",\"value\":\"中文😀\\n\\\"批注\\\"\"}}"}}) {
                session.postCommand(".uno:" + entry.first + "?KiyoriInvocation:string=abc", entry.second);
                expect(state.lastArguments == entry.second && session.takeCommandResults().size() == 1);
                rejected([&] { session.postCommand(".uno:" + entry.first + "?KiyoriInvocation:string=abc", "{}"); });
            }
            rejected([&] { session.postCommand(".uno:Color?KiyoriInvocation:string=abc", "{\"Color\":{\"type\":\"long\",\"value\":-1}}"); });
            rejected([&] { session.postCommand(".uno:Color?KiyoriInvocation:string=abc", "{\"Color\":{\"type\":\"long\",\"value\":01}}"); });
            rejected([&] { session.postCommand(".uno:FontHeight?KiyoriInvocation:string=abc", "{\"FontHeight.Height\":{\"type\":\"any\",\"value\":{\"type\":\"double\",\"value\":12.}}}"); });
            rejected([&] { session.postCommand(".uno:FontHeight?KiyoriInvocation:string=abc", "{\"FontHeight.Height\":{\"type\":\"any\",\"value\":{\"type\":\"double\",\"value\":999}}}"); });
            rejected([&] { session.postCommand(".uno:InsertAnnotation?KiyoriInvocation:string=abc", "{\"Text\":{\"type\":\"string\",\"value\":\"x\"},\"Extra\":true}"); });
            rejected([&] { session.postCommand(".uno:SetHyperlink?KiyoriInvocation:string=abc", "{\"Hyperlink.Text\":{\"type\":\"string\",\"value\":\"x\"},\"Hyperlink.URL\":{\"type\":\"string\",\"value\":\"javascript:alert(1)\"}}"); });
            rejected([&] { session.postCommand(".uno:SetHyperlink?KiyoriInvocation:string=abc", "{\"Hyperlink.Text\":{\"type\":\"string\",\"value\":\"\"},\"Hyperlink.URL\":{\"type\":\"string\",\"value\":\"https://example.com\"}}"); });
            rejected([&] { session.postCommand(".uno:Save?KiyoriInvocation:string=abc", "{}"); });
            for (const auto& width : {"0", "1919", "86401", "05400", "99999999999999999999", "1.0", "-1"}) {
                rejected([&] { session.postCommand(".uno:BrowseView?KiyoriInvocation:string=abc",
                    std::string("{\"WidthTwips\":{\"type\":\"long\",\"value\":") + width + "},\"HeightTwips\":{\"type\":\"long\",\"value\":10800}}"); });
            }
            rejected([&] { session.postCommand(".uno:CharFontName?KiyoriInvocation:string=abc", "{\"CharFontName.FamilyName\":{\"type\":\"string\",\"value\":\"Arial\"}}"); });
            for (const auto& column : {"0", "21", "01", "-1", "99999999999999999999", "1.0"}) {
                rejected([&] { session.postCommand(".uno:InsertTable?KiyoriInvocation:string=abc",
                    std::string("{\"Columns\":{\"type\":\"short\",\"value\":") + column + "},\"Rows\":{\"type\":\"short\",\"value\":3},\"Flags\":{\"type\":\"long\",\"value\":11}}"); });
            }
            for (const auto& flags : {"0", "3", "10", "15"}) {
                rejected([&] { session.postCommand(".uno:InsertTable?KiyoriInvocation:string=abc",
                    std::string("{\"Columns\":{\"type\":\"short\",\"value\":3},\"Rows\":{\"type\":\"short\",\"value\":3},\"Flags\":{\"type\":\"long\",\"value\":") + flags + "}}"); });
            }
            rejected([&] { session.postCommand(".uno:Bold", "{}"); });
            rejected([&] { session.postCommand(".uno:Bold?KiyoriInvocation:string=abc&Other=1", "{}"); });
            rejected([&] { session.open("/other.docx", LOK_DOCTYPE_TEXT); });
            auto tile = session.paint({0, 5, 7, 100, 200, 8, 16});
            expect(tile.mode == LOK_TILEMODE_BGRA && tile.pixels.size() == 512 && tile.pixels.back() == 0x5a);
            expect(tile.revision == 1);
            state.active->callback(LOK_CALLBACK_DOCUMENT_SIZE_CHANGED, "", state.active->callbackData);
            expect(session.revision() == 2);
            rejected([&] { session.paint({1, 5, 7, 100, 200, 8, 16}); });
            rejected([&] { session.paint({0, 5, 7, 100, 200, 2049, 16}); });
            rejected([&] { session.paint({0, INT_MAX, 7, 100, 200, 8, 16}); });
            expect(state.paints == 1);
            state.failPaint = true;
            try { session.paint({0, 5, 7, 100, 200, 8, 16}); expect(false); }
            catch (const std::runtime_error& error) { expect(std::string(error.what()) == "Office tile rendering failed"); }
            state.failPaint = false;
            const int view = state.currentView;
            auto inspected = session.inspect("/sealed.docx", LOK_DOCTYPE_TEXT);
            expect(inspected.pageCount == 2 && state.live == 1 && state.currentView == view);
            expect(state.lastOptions.find("ReadOnly=true") != std::string::npos);
            state.failLoad = true;
            rejected([&] { session.inspect("/missing.docx", LOK_DOCTYPE_TEXT); });
            expect(state.live == 1 && state.currentView == view);
            state.failLoad = false;
            state.badSize = true;
            rejected([&] { session.inspect("/bad-size.docx", LOK_DOCTYPE_TEXT); });
            expect(state.live == 1 && state.currentView == view);
            state.badSize = false;
            const auto oldRectangles = state.rectangles;
            state.rectangles = "bad";
            rejected([&] { session.inspect("/bad-geometry.docx", LOK_DOCTYPE_TEXT); });
            expect(state.live == 1 && state.currentView == view);
            state.rectangles = oldRectangles;
            state.nextType = LOK_DOCTYPE_PRESENTATION;
            rejected([&] { session.inspect("/wrong.pptx", LOK_DOCTYPE_TEXT); });
            expect(state.live == 1 && state.currentView == view);
            expect(session.save("/out.docx", "docx") && state.saved == 1 && state.lastFormat == "docx");
            rejected([&] { session.save("/input.docx", "docx"); });
            rejected([&] { session.save("/out.xlsx", "xlsx"); });
            state.saveSuccess = false;
            expect(!session.save("/out2.docx", "docx"));
            auto wrongThread = std::async(std::launch::async, [&] {
                try { session.describe(); return false; } catch (const std::runtime_error&) { return true; }
            });
            expect(wrongThread.get());
            session.close(); session.close();
            expect(state.live == 0 && state.freeErrors > 0);
        }
        setup(state); state.nextType = LOK_DOCTYPE_TEXT;
        {
            Session session(&state.office);
            session.open("/commands.docx", LOK_DOCTYPE_TEXT);
            auto callback = state.active->callback;
            auto callbackData = state.active->callbackData;
            auto producer = std::async(std::launch::async, [&] {
                for (int i = 0; i < 64; ++i) callback(LOK_CALLBACK_UNO_COMMAND_RESULT, "{}", callbackData);
            });
            producer.get();
            expect(session.takeCommandResults().size() == 64);
            for (int i = 0; i < 65; ++i) callback(LOK_CALLBACK_UNO_COMMAND_RESULT, "{}", callbackData);
            rejected([&] { session.takeCommandResults(); });
            rejected([&] { session.postCommand(".uno:Bold?KiyoriInvocation:string=abc", "{}"); });
            session.close();
            session.open("/next.docx", LOK_DOCTYPE_TEXT);
            expect(session.takeCommandResults().empty());
            const std::string oversized(65537, 'x');
            state.active->callback(LOK_CALLBACK_UNO_COMMAND_RESULT, oversized.c_str(), state.active->callbackData);
            rejected([&] { session.takeCommandResults(); });
            session.close();
        }
        setup(state); state.nextType = LOK_DOCTYPE_TEXT;
        {
            Session session(&state.office);
            session.open("/selection.docx", LOK_DOCTYPE_TEXT);
            expect(session.interaction().size() == 7 && session.interaction()[0] == "0");
            session.selectText(LOK_SETTEXTSELECTION_RESET, 100, 200);
            expect(session.interaction()[2] == "100, 200, 0, 240");
            rejected([&] { session.selectText(3, 100, 200); });
            rejected([&] { session.selectText(2, -1, 200); });
            rejected([&] { session.selectText(2, 12000, 200); });
            auto callback = state.active->callback;
            auto data = state.active->callbackData;
            auto producer = std::async(std::launch::async, [&] {
                for (int i = 0; i < 10000; ++i) callback(LOK_CALLBACK_TEXT_SELECTION, "1,2,3,4", data);
                callback(LOK_CALLBACK_CURSOR_VISIBLE, "false", data);
            });
            producer.get();
            auto interaction = session.interaction();
            expect(interaction[0] == "10002" && interaction[3] == "1,2,3,4" && interaction[6] == "false");
            callback(LOK_CALLBACK_TEXT_SELECTION, std::string(524289, 'x').c_str(), data);
            rejected([&] { session.interaction(); });
            callback(LOK_CALLBACK_TEXT_SELECTION, "", data);
            rejected([&] { session.selectText(2, 100, 200); });
            session.close(); session.open("/fresh.docx", LOK_DOCTYPE_TEXT);
            expect(session.interaction()[0] == "0" && session.interaction()[3].empty());
            session.close();
        }
        setup(state); state.nextType = LOK_DOCTYPE_SPREADSHEET;
        {
            Session session(&state.office);
            auto description = session.open("/input.xlsx", LOK_DOCTYPE_SPREADSHEET);
            rejected([&] { session.selectText(2, 100, 200); });
            expect(description.pageCount == -1 && description.parts == 3 && description.pages.empty());
            expect(session.partNames() == std::vector<std::string>({"工作表😀0", "工作表😀1", "工作表😀2"}));
            auto switched = session.setPart(2);
            expect(switched.currentPart == 2 && state.selectedPart == 2);
            auto sheet = session.sheetGeometry();
            expect(sheet.size() == 4 && sheet[0] == "2" && sheet[1] == "12" && sheet[2] == "30");
            state.usedRow = -1;
            rejected([&] { session.sheetGeometry(); });
            state.usedRow = 30;
            state.failSheetGeometry = true;
            rejected([&] { session.sheetGeometry(); });
            state.failSheetGeometry = false;
            rejected([&] { session.setPart(3); });
            state.ignorePartSwitch = true;
            rejected([&] { session.setPart(1); });
            state.ignorePartSwitch = false;
            auto tile = session.paint({2, 5, 7, 100, 200, 4, 4});
            expect(state.active->part == 2 && state.lastPaintPart == 2 && tile.pixels.size() == 64);
            state.tileMode = -1;
            rejected([&] { session.paint({2, 5, 7, 100, 200, 4, 4}); });
            state.tileMode = LOK_TILEMODE_RGBA;
            expect(session.paint({2, 5, 7, 100, 200, 4, 4}).mode == LOK_TILEMODE_RGBA);
            session.close();
        }
        setup(state); state.nextType = LOK_DOCTYPE_PRESENTATION;
        {
            Session session(&state.office);
            rejected([&] { session.open("/mismatch.docx", LOK_DOCTYPE_TEXT); });
            expect(state.live == 1); // 错误打开仍持有资源，直到明确关闭。
            session.close();
        }
        // 短函数表与缺失指针必须在调用前失败；不允许回到旧 geometry 路径冒充成功。
        for (int fault = 0; fault < 4; ++fault) {
            setup(state); state.nextType = LOK_DOCTYPE_SPREADSHEET;
            if (fault == 0) state.docApi.nSize = offsetof(LibreOfficeKitDocumentClass, paintPartTile) + sizeof(state.docApi.paintPartTile);
            if (fault == 1) state.docApi.nSize = offsetof(LibreOfficeKitDocumentClass, getDataArea) + sizeof(state.docApi.getDataArea) - 1;
            if (fault == 2) state.docApi.getDataArea = nullptr;
            if (fault == 3) state.docApi.getCommandValues = nullptr;
            Session session(&state.office);
            rejected([&] { session.open("/short.xlsx", LOK_DOCTYPE_SPREADSHEET); });
            session.close();
        }
        const auto size = state.api.nSize;
        state.api.nSize = offsetof(LibreOfficeKitClass, freeError) + 1;
        rejected([&] { Session session(&state.office); });
        state.api.nSize = size;
        expect(state.live == 0);
        std::cout << assertions << " native office assertions PASS\n";
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
