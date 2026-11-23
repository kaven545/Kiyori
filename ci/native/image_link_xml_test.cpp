#include "plugins/StreamXmlPlugin.h"
#include <iostream>
#include <stdexcept>

using streamnative::PluginState;
using streamnative::StreamXmlPlugin;

static void expectState(StreamXmlPlugin& plugin, const std::u16string& text,
                        PluginState expected) {
    for (char16_t c : text) plugin.processChar(c, false);
    if (plugin.state() != expected) throw std::runtime_error("XML image boundary mismatch");
}

int main() {
    // 逐字符驱动真实 Android C++ 插件，覆盖任意网络分片的最细边界。
    StreamXmlPlugin inlineLink(true, true);
    expectState(inlineLink, u"prefix<link type=\"image\" id=\"i1\">", PluginState::PROCESSING);
    expectState(inlineLink, u"image</link>", PluginState::IDLE);
    StreamXmlPlugin selfClosing(true, true);
    expectState(selfClosing, u"prefix<LINK id='i2' type='image'/>", PluginState::IDLE);
    StreamXmlPlugin quoted(true, true);
    expectState(quoted, u"prefix<link title='a > b' type='image' id='i3'>", PluginState::PROCESSING);
    expectState(quoted, u"image</LINK>", PluginState::IDLE);
    StreamXmlPlugin unfinished(true, true);
    expectState(unfinished, u"prefix<link type=\"image\" id=\"i4", PluginState::TRYING);
    StreamXmlPlugin ordinary(true, true);
    expectState(ordinary, u"prefix<ordinary>", PluginState::IDLE);
    StreamXmlPlugin toolResult(true, true);
    expectState(toolResult, u"prefix<tool_result name='read_file'>", PluginState::PROCESSING);
    expectState(toolResult, u"<content><link type='image' id='i5'/></content></tool_result>", PluginState::IDLE);
    std::cout << "XML image boundaries: 9 checks passed\n";
}
