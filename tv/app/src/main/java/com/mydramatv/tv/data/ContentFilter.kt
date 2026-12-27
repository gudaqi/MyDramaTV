package com.mydramatv.tv.data

/**
 * TV 客户端少儿不宜分类与内容双重安全过滤器，配合 Go 核心服务端过滤，
 * 确保家庭客厅电视大屏不展示成人、伦理、福利等少儿不宜分类与片源。
 */
object ContentFilter {

    private val blockedCategoryKeywords = listOf(
        "伦理", "理论", "福利", "成人", "情色", "色情", "三级", "写真",
        "午夜", "深夜", "限制级", "r级", "18+", "18禁", "禁片", "禁忌",
        "无码", "有码", "里番", "肉番", "h漫", "绅士", "色播", "秀场",
        "性爱", "情欲", "诱惑", "偷拍", "自拍", "丝袜", "美腿", "sm",
        "麻豆", "精东", "天美传媒", "果冻传媒", "蜜桃传媒", "星空传媒", "杏吧",
        "草榴", "老司机", "抖阴", "色诱", "淫", "嫖", "裸聊", "艳照",
        "热舞", "美女热舞", "韩国主播", "美女主播", "女优", "av女优",
        "日本有码", "日本无码", "欧美情色", "亚洲情色", "中文字幕", "国产自拍",
        "国产传媒", "动漫成人", "成人动漫", "成人电影", "成人影院", "午夜剧场",
        "午夜影院", "午夜福利", "福利视频", "福利电影", "私密", "涩涩", "污漫",
        "adult", "nsfw", "porn", "xxx", "erotic", "hentai", "jav", "18only"
    )

    private val blockedTitleKeywords = listOf(
        "伦理片", "三级片", "福利片", "成人片", "情色片", "色情", "无码", "有码",
        "18禁", "18+", "麻豆传媒", "果冻传媒", "精东影业", "天美传媒", "里番", "肉番",
        "午夜福利", "午夜剧场", "女优", "av解说", "偷拍", "裸聊", "色播", "nsfw", "porn", "hentai"
    )

    /**
     * 判断分类名称、直播分组名称或站点名称是否命中少儿不宜规则。
     *
     * @param name 待检测名称
     * @return true 表示应被过滤隐藏，false 表示安全
     */
    fun isBlockedCategory(name: String): Boolean {
        val normalized = name.trim().lowercase()
        if (normalized.isEmpty()) return false
        if (normalized == "av" || normalized.startsWith("av ") || normalized.endsWith(" av") ||
            normalized.contains("av片") || normalized.contains("av区")
        ) {
            return true
        }
        return blockedCategoryKeywords.any { normalized.contains(it) }
    }

    /**
     * 判断单部影视点播条目是否命中少儿不宜分类或标题特征。
     *
     * @param item 影视点播条目
     * @return true 表示应被过滤
     */
    fun isBlockedVod(item: VodItem): Boolean {
        if (isBlockedCategory(item.typeName)) return true
        val lowerTitle = item.title.trim().lowercase()
        return blockedTitleKeywords.any { lowerTitle.contains(it) }
    }

    /**
     * 过滤影视点播分类列表，剔除所有少儿不宜分类。
     *
     * @param categories 原始分类列表
     * @return 安全分类列表
     */
    fun filterCategories(categories: List<VodCategory>): List<VodCategory> =
        categories.filterNot { isBlockedCategory(it.name) }

    /**
     * 过滤影视点播条目列表，剔除少儿不宜内容。
     *
     * @param items 原始影片列表
     * @return 安全影片列表
     */
    fun filterVods(items: List<VodItem>): List<VodItem> =
        items.filterNot { isBlockedVod(it) }

    /**
     * 过滤电视直播分组与频道列表，剔除少儿不宜分组与频道。
     *
     * @param groups 原始直播分组列表
     * @return 安全直播分组列表
     */
    fun filterLiveGroups(groups: List<LiveGroup>): List<LiveGroup> {
        return groups.mapNotNull { group ->
            if (isBlockedCategory(group.name)) return@mapNotNull null
            val safeChannels = group.channels.filterNot { ch ->
                val lowerName = ch.name.trim().lowercase()
                isBlockedCategory(ch.group) || blockedTitleKeywords.any { lowerName.contains(it) }
            }
            if (safeChannels.isEmpty()) null else group.copy(channels = safeChannels)
        }
    }
}
