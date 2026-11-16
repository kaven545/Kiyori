package com.kiyori.runtime.browser.browser

import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import org.json.JSONObject

// 复用上游稳定布局、iframe/visual viewport 与遮挡检查；导航结算仍归 Kiyori 既有 owner。
internal fun StandardBrowserSessionTools.prepareBrowserClickTarget(
    session: BrowserToolSession,
    ref: String?,
    selector: String?
): JSONObject? {
    val resolveTarget =
        if (ref != null) {
            """
            ${browserRefResolverScript()}
            const resolved = __operitResolveRef(${JSONObject.quote(ref)});
            if (!resolved) {
                return JSON.stringify({ ok: false, error: "ref_not_found" });
            }
            const target = resolved.element;
            const targetWindow = resolved.window;
            """.trimIndent()
        } else {
            """
            const target = document.querySelector(${JSONObject.quote(requireNotNull(selector))});
            if (!target) {
                return JSON.stringify({ ok: false, error: "selector_not_found" });
            }
            const targetWindow = target.ownerDocument.defaultView;
            """.trimIndent()
        }
    val script =
        """
        (async function() {
            try {
                $resolveTarget
                const targetDocument = target.ownerDocument;


                // Smooth scrolling can leave the old rect valid until the next layout. Scroll
                // instantly, including ancestor frames, then require stable visible geometry.
                target.scrollIntoView({ behavior: "instant", block: "center", inline: "center" });
                let currentWindow = targetWindow;
                while (currentWindow !== window) {
                    const frame = currentWindow.frameElement;
                    if (!frame) throw new Error("frame_not_reachable");
                    frame.scrollIntoView({ behavior: "instant", block: "center", inline: "center" });
                    currentWindow = frame.ownerDocument.defaultView;
                }
                const intersect = (a, b) => ({
                    left: Math.max(a.left, b.left), top: Math.max(a.top, b.top),
                    right: Math.min(a.right, b.right), bottom: Math.min(a.bottom, b.bottom)
                });
                const measure = () => {
                    if (!target.isConnected) throw new Error("click_target_detached");
                    const localRect = target.getBoundingClientRect();
                    let visible = intersect(localRect, {
                        left: 0, top: 0, right: targetWindow.innerWidth, bottom: targetWindow.innerHeight
                    });
                    const frames = [];
                    let childWindow = targetWindow;
                    while (childWindow !== window) {
                        const frame = childWindow.frameElement;
                        if (!frame || frame.offsetWidth <= 0 || frame.offsetHeight <= 0) {
                            throw new Error("frame_not_visible");
                        }
                        const bounds = frame.getBoundingClientRect();
                        const scaleX = bounds.width / frame.offsetWidth;
                        const scaleY = bounds.height / frame.offsetHeight;
                        if (scaleX <= 0 || scaleY <= 0) throw new Error("frame_not_visible");
                        const originX = bounds.left + frame.clientLeft * scaleX;
                        const originY = bounds.top + frame.clientTop * scaleY;
                        const parentWindow = frame.ownerDocument.defaultView;
                        frames.push({ frame, parentWindow, scaleX, scaleY, originX, originY });
                        visible = intersect({
                            left: originX + visible.left * scaleX,
                            top: originY + visible.top * scaleY,
                            right: originX + visible.right * scaleX,
                            bottom: originY + visible.bottom * scaleY
                        }, { left: 0, top: 0, right: parentWindow.innerWidth, bottom: parentWindow.innerHeight });
                        childWindow = parentWindow;
                    }
                    const viewport = window.visualViewport;
                    if (!viewport) throw new Error("visual_viewport_unavailable");
                    visible = intersect(visible, {
                        left: viewport.offsetLeft, top: viewport.offsetTop,
                        right: viewport.offsetLeft + viewport.width,
                        bottom: viewport.offsetTop + viewport.height
                    });
                    if (visible.right <= visible.left || visible.bottom <= visible.top) {
                        throw new Error("element_outside_viewport");
                    }
                    const rootX = (visible.left + visible.right) / 2;
                    const rootY = (visible.top + visible.bottom) / 2;
                    let localX = rootX;
                    let localY = rootY;
                    let hitTarget = true;
                    for (let index = frames.length - 1; index >= 0; index--) {
                        const item = frames[index];
                        if (item.parentWindow.document.elementFromPoint(localX, localY) !== item.frame) {
                            hitTarget = false;
                        }
                        localX = (localX - item.originX) / item.scaleX;
                        localY = (localY - item.originY) / item.scaleY;
                    }
                    const hit = targetDocument.elementFromPoint(localX, localY);
                    hitTarget = hitTarget && (hit === target || (hit !== null && target.contains(hit)));
                    return {
                        rect: { left: localRect.left, top: localRect.top, right: localRect.right, bottom: localRect.bottom },
                        point: { x: rootX - viewport.offsetLeft, y: rootY - viewport.offsetTop },
                        targetPoint: { x: localX, y: localY },
                        viewport: {
                            width: viewport.width, height: viewport.height,
                            offsetLeft: viewport.offsetLeft, offsetTop: viewport.offsetTop
                        },
                        hitTarget
                    };
                };
                let geometry;
                let previousSignature = "";
                let stableSamples = 0;
                const deadline = performance.now() + 3000;
                while (performance.now() < deadline) {
                    const measured = measure();
                    const signature = JSON.stringify(measured);
                    stableSamples = signature === previousSignature ? stableSamples + 1 : 0;
                    if (stableSamples >= 1) {
                        if (!measured.hitTarget) throw new Error("element_obscured");
                        geometry = measured;
                        break;
                    }
                    previousSignature = signature;
                    await new Promise(resolve => window.setTimeout(resolve, 32));
                }
                if (!geometry) throw new Error("element_layout_unstable");

                return JSON.stringify({ ok: true, ...geometry });
            } catch (error) {
                return JSON.stringify({ ok: false, error: String(error) });
            }
        })();
        """.trimIndent()
    return runJsonScript(session.webView, script, "click_target_preparation_error")
}
