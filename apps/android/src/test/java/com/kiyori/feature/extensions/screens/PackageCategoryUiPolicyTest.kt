package com.kiyori.feature.extensions.screens

import com.kiyori.design.theme.kiyoriIconRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PackageCategoryUiPolicyTest {
    @Test
    fun `preset categories retain distinct glyphs and share functional colors`() {
        val visuals = PACKAGE_CATEGORY_PRESET_LABELS.map(::resolvePackageCategoryVisual)

        assertEquals(visuals.size, visuals.map { visual -> visual.icon }.toSet().size)
        visuals.forEach { visual ->
            val role = checkNotNull(kiyoriIconRole(visual.icon.toImageVector().name))
            assertEquals(role.lightIcon, visual.palette.lightIcon)
            assertEquals(role.lightContainer, visual.palette.lightContainer)
            assertEquals(role.darkIcon, visual.palette.darkIcon)
            assertEquals(role.darkContainer, visual.palette.darkContainer)
        }
    }

    @Test
    fun `preset category icons match their semantic type`() {
        val expectedIcons =
            mapOf(
                "Search" to PackageCategoryIcon.SEARCH,
                "Life" to PackageCategoryIcon.FAVORITE,
                "File" to PackageCategoryIcon.FOLDER,
                "Media" to PackageCategoryIcon.PLAY_CIRCLE,
                "Draw" to PackageCategoryIcon.PALETTE,
                "Academic" to PackageCategoryIcon.MENU_BOOK,
                "Development" to PackageCategoryIcon.CODE,
                "Automation" to PackageCategoryIcon.AUTO_MODE,
                "Chat" to PackageCategoryIcon.FORUM,
                "Memory" to PackageCategoryIcon.MEMORY,
                "Network" to PackageCategoryIcon.LANGUAGE,
                "System" to PackageCategoryIcon.SETTINGS,
                "Other" to PackageCategoryIcon.WIDGETS,
            )

        assertEquals(
            expectedIcons,
            PACKAGE_CATEGORY_PRESET_LABELS.associateWith { category ->
                resolvePackageCategoryVisual(category).icon
            },
        )
    }

    @Test
    fun `legacy operit category aliases normalize to canonical bilingual categories`() {
        assertEquals("Automation", normalizePackageCategoryLabel("Automatic"))
        assertEquals("Automation", normalizePackageCategoryLabel("Workflow"))
        assertEquals("Automation", normalizePackageCategoryLabel("UI_AUTOMATION"))
        assertEquals("Other", normalizePackageCategoryLabel("Utility"))
        assertEquals("Other", normalizePackageCategoryLabel("ToolPkg"))
        assertEquals("Other", normalizePackageCategoryLabel("Experimental"))
        assertEquals("Other", normalizePackageCategoryLabel("未分类"))
        assertEquals("Search", normalizePackageCategoryLabel("联网搜索"))
        assertEquals("AI 创作" to "AI Creation", resolvePackageCategoryBilingualLabels("Draw"))
        assertEquals("联网搜索", resolvePackageCategoryDisplayLabel("Search", isChinese = true))
        assertEquals("Web Search", resolvePackageCategoryDisplayLabel("Search", isChinese = false))
    }

    @Test
    fun `known category case variants use one canonical identity`() {
        val canonical = resolvePackageCategoryVisual("Draw")
        val caseVariant = resolvePackageCategoryVisual("  draw ")

        assertEquals("Draw", caseVariant.categoryLabel)
        assertEquals(canonical.icon, caseVariant.icon)
        assertEquals(canonical.palette, caseVariant.palette)
    }

    @Test
    fun `custom category Apps identity is stable without random hues`() {
        val research = resolvePackageCategoryVisual("Research")
        val researchCaseVariant = resolvePackageCategoryVisual(" research ")
        val translation = resolvePackageCategoryVisual("Translation")

        assertEquals(PackageCategoryIcon.APPS, research.icon)
        assertEquals(research.palette, researchCaseVariant.palette)
        assertEquals(research.palette, translation.palette)
        assertNotEquals(research.categoryLabel, translation.categoryLabel)
    }

    @Test
    fun `category labels sort by ergonomic priority with Other last`() {
        val categories =
            listOf("Other", "chat", "workflow", "Draw", "Search", "CustomCat")
                .sortedWith(packageCategoryComparator())

        assertEquals(
            listOf("Search", "Draw", "workflow", "chat", "CustomCat", "Other"),
            categories,
        )
    }

    @Test
    fun `english and Chinese names expose one A to Z initial contract`() {
        assertEquals('A', packageNameInitialLetter("Apple"))
        assertEquals('E', packageNameInitialLetter("Éclair"))
        assertEquals('A', packageNameInitialLetter("阿里搜索"))
        assertEquals('B', packageNameInitialLetter("百度绘图"))
        assertEquals('C', packageNameInitialLetter("长安工具"))
        assertEquals('Z', packageNameInitialLetter("字节工具"))
        assertEquals(null, packageNameInitialLetter("12306"))
    }

    @Test
    fun `package names mix english and Chinese initials in one A to Z sequence`() {
        val packages =
            listOf(
                orderingItem("Tavily Search", "tavily"),
                orderingItem("字节工具", "byte_tools"),
                orderingItem("OpenAI Draw", "openai_draw"),
                orderingItem("阿里搜索", "ali_search"),
                orderingItem("长安工具", "changan"),
                orderingItem("百度绘图", "baidu_draw"),
                orderingItem("12306", "railway"),
            )
        val sorted =
            packages.sortedWith(
                packageDisplayNameComparator(
                    displayNameSelector = OrderingItem::displayName,
                    internalNameSelector = OrderingItem::internalName,
                ),
            )

        assertEquals(
            listOf(
                "阿里搜索",
                "百度绘图",
                "长安工具",
                "OpenAI Draw",
                "Tavily Search",
                "字节工具",
                "12306",
            ),
            sorted.map(OrderingItem::displayName),
        )
    }

    @Test
    fun `internal package name makes equal display names stable`() {
        val packages =
            listOf(
                orderingItem("工具", "z_package"),
                orderingItem("工具", "a_package"),
            )
        val sorted =
            packages.sortedWith(
                packageDisplayNameComparator(
                    displayNameSelector = OrderingItem::displayName,
                    internalNameSelector = OrderingItem::internalName,
                ),
            )

        assertEquals(
            listOf("a_package", "z_package"),
            sorted.map(OrderingItem::internalName),
        )
    }

    private fun orderingItem(
        displayName: String,
        internalName: String,
    ): OrderingItem =
        OrderingItem(
            displayName = displayName,
            internalName = internalName,
        )

    private data class OrderingItem(
        val displayName: String,
        val internalName: String,
    )
}
