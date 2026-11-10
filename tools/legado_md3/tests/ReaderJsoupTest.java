import org.mozilla.javascript.Context;
import org.mozilla.javascript.Wrapper;
import org.seimicrawler.xpath.JXDocument;

final class ReaderJsoupTest {
    public static void main(String[] args) throws Exception {
        var host = org.jsoup.Jsoup.class;
        var reader = io.legado.embedded.jsoup.Jsoup.class;
        if (host.getName().equals(reader.getName())) throw new AssertionError("Both parsers must coexist");
        var html = "<div class='chapter'><a href='/a'>第 1 章</a><a href='/b'>第 2 章</a></div>";
        var doc = io.legado.embedded.jsoup.Jsoup.parse(html);
        var xpath = JXDocument.create(doc);
        if (!"/a".equals(xpath.selOne("//div[@class='chapter']/a[1]/@href"))) {
            throw new AssertionError("XPath must use the reader's relocated Document");
        }
        // 书源规则中已有的 org.jsoup 类名应继续解析到阅读版本。
        var loader = new ClassLoader(ReaderJsoupTest.class.getClassLoader()) {
            @Override
            public Class<?> loadClass(String name) throws ClassNotFoundException {
                String prefix = "org.jsoup.";
                if (name.startsWith(prefix)) name = "io.legado.embedded.jsoup." + name.substring(prefix.length());
                return super.loadClass(name);
            }
        };
        try (var context = Context.enter()) {
            context.setApplicationClassLoader(loader);
            var scope = context.initStandardObjects();
            var result = context.evaluateString(scope,
                "String(org.jsoup.Jsoup.parse('<p>原版规则</p>').selectFirst('p').text())",
                "reader-rule", 1, null);
            var parsed = context.evaluateString(scope, "org.jsoup.Jsoup.parse('<p>chapter</p>')",
                "reader-rule", 1, null);
            if (!"原版规则".equals(Context.toString(result)) ||
                !(((Wrapper) parsed).unwrap() instanceof io.legado.embedded.jsoup.nodes.Document)) {
                throw new AssertionError("Legacy script lookup must resolve the reader parser");
            }
        }
        System.out.println("Host and reader Jsoup coexist; relocated XPath and Rhino legacy lookup passed");
    }
}
