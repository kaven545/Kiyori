#pragma once

#define LOK_USE_UNSTABLE_API
#include "upstream/LibreOfficeKit.h"
#include "upstream/LibreOfficeKitEnums.h"
#include <atomic>
#include <cstdint>
#include <string>
#include <thread>
#include <vector>
#include <deque>
#include <mutex>
#include <array>

namespace kiyori::office {

struct Rectangle { int left; int top; int width; int height; };
struct Description {
    int type;
    int parts;
    int currentPart;
    int widthTwips;
    int heightTwips;
    // Writer 以真实页框计数；Calc 普通网格没有已计算的纸张页数。
    int pageCount;
    std::vector<Rectangle> pages;
};
struct TileSpec { int part; int left; int top; int width; int height; int pixelsWide; int pixelsHigh; };
struct Tile { int mode; std::uint64_t revision; std::vector<unsigned char> pixels; };

std::string fileUrl(const std::string& path);
std::vector<Rectangle> pageRectangles(const std::string& text);

// 调用者独占进程级 LOK 和专用线程；本对象只持有一个活动文档，不销毁进程级 Office。
class Session final {
public:
    explicit Session(LibreOfficeKit* office);
    ~Session();
    Session(const Session&) = delete;
    Session& operator=(const Session&) = delete;
    Description open(const std::string& path, int expectedType);
    Description describe();
    Description setPart(int part);
    std::vector<std::string> partNames();
    std::vector<std::string> sheetGeometry();
    void postCommand(const std::string& command, const std::string& arguments);
    void commitText(const std::string& command, const std::string& text);
    std::vector<std::string> takeCommandResults();
    void selectText(int type, int x, int y);
    std::vector<std::string> interaction();
    Tile paint(const TileSpec& spec);
    bool save(const std::string& path, const std::string& format);
    Description inspect(const std::string& path, int expectedType);
    void close();
    std::uint64_t revision() const { return revision_.load(); }

private:
    LibreOfficeKit* office_;
    LibreOfficeKitDocument* document_ = nullptr;
    const std::thread::id thread_;
    std::string sourceUrl_;
    std::atomic<std::uint64_t> revision_{0};
    std::mutex resultsMutex_;
    std::deque<std::string> commandResults_;
    std::size_t resultBytes_ = 0;
    std::atomic<bool> resultsLost_{false};
    std::mutex interactionMutex_;
    std::array<std::string, 5> interaction_{{"", "", "", "", "true"}};
    std::uint64_t interactionRevision_ = 0;
    std::atomic<bool> interactionLost_{false};
    void checkThread() const;
    void checkDocument() const;
    void dispatchCommand(const std::string& command, const std::string& name, const std::string& arguments = "{}");
    void checkError(const char* operation);
    void validateDocument(LibreOfficeKitDocument* document);
    Description describe(LibreOfficeKitDocument* document);
    static void callback(int type, const char* payload, void* data) noexcept;
};
}
