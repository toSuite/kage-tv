package com.tosuite.kagetv.data

import java.util.Locale

object I18n {
    private var lang: String = "en"

    fun init(pref: String) {
        lang = when (pref) {
            "zh" -> "zh"
            "en" -> "en"
            else -> if (Locale.getDefault().language.startsWith("zh")) "zh" else "en"
        }
    }

    fun t(key: String): String {
        val dict = if (lang == "zh") zh else en
        return dict[key] ?: en[key] ?: key
    }

    fun tf(key: String, vararg args: Any): String = String.format(t(key), *args)

    fun langDisplayName(pref: String): String = when (pref) {
        "zh" -> "简体中文"
        "en" -> "English"
        else -> if (lang == "zh") "跟随系统 (Auto)" else "Auto (System)"
    }

    private val zh = mapOf(
        "tab_home" to "首页",
        "tab_search" to "搜索",
        "tab_favorites" to "收藏",
        "tab_settings" to "设置",
        "sec_resume" to "继续观看",
        "sec_libraries" to "媒体库",
        "sec_similar" to "同类型推荐",
        "sec_cast" to "演职员",
        "cast_more" to "全部 (%d)",
        "role_director" to "导演",
        "sec_seasons" to "剧集选季",
        "sec_episodes" to "分集列表",
        "sort_date_added" to "入库时间",
        "sort_year" to "上映年份",
        "sort_rating" to "评分",
        "sort_name" to "名称",
        "sort_random" to "随机",
        "year_all" to "全部年份",
        "year_recent3" to "近3年",
        "year_2020s" to "2020s",
        "year_2010s" to "2010s",
        "year_2000s" to "2000s",
        "year_1990s" to "1990s",
        "year_pre1990" to "≤1989",
        "genre_all" to "全部类型",
        "view_grid" to "海报墙",
        "view_list" to "列表",
        "btn_play" to "▶ 立即播放",
        "btn_resume" to "▶ 继续播放",
        "btn_fav_on" to "♥ 已收藏",
        "btn_fav_off" to "♡ 收藏",
        "lbl_source" to "片源",
        "lbl_audio" to "音轨",
        "lbl_subtitle" to "字幕",
        "default_track" to "默认",
        "none_track" to "无",
        "sub_off" to "关闭",
        "tag_external" to "[外挂]",
        "login_title" to "连接 Emby / Jellyfin 服务器",
        "login_url" to "服务器地址 (如 https://emby.example.com)",
        "login_user" to "用户名",
        "login_pass" to "密码",
        "login_alias" to "别名（可选）",
        "login_ua" to "自定义 User-Agent（可选，留空用全局默认）",
        "login_submit" to "登录并保存",
        "login_cancel" to "返回",
        "search_hint" to "输入片名关键词后按确认搜索",
        "search_btn" to "搜索",
        "empty" to "暂无内容",
        "loading" to "加载中...",
        "settings_title" to "设置",
        "sec_servers" to "服务器管理",
        "sec_general" to "常规设置",
        "sec_about" to "关于",
        "add_server" to "+ 添加新服务器",
        "active_tag" to " [当前]",
        "delete_btn" to "删除",
        "setting_lang" to "界面语言 / Language",
        "setting_autoplay" to "剧集播完自动连播下一集",
        "setting_clear_cache" to "清空本地缓存（元数据 + 海报）",
        "cache_cleared" to "缓存已清空",
        "on" to "开启",
        "off" to "关闭",
        "version_label" to "版本",
        "github_label" to "GitHub",
        "next_up_title" to "即将播放下一集",
        "next_up_countdown" to "%d 秒后自动开始...",
        "next_up_play_now" to "▶ 立即播放",
        "next_up_cancel" to "取消并返回",
        "player_hint" to "←/→ 快退快进15s  •  OK 暂停/菜单  •  ↑/↓ 显示隐藏状态栏  •  Back 返回",
        "hud_buffering" to "缓冲中",
        "hud_buffered" to "已缓冲 +%ds",
        "ep_count" to "%d集",
        "btn_pause" to "⏸ 暂停",
        "btn_play_short" to "▶ 播放"
    )

    private val en = mapOf(
        "tab_home" to "Home",
        "tab_search" to "Search",
        "tab_favorites" to "Favorites",
        "tab_settings" to "Settings",
        "sec_resume" to "Continue Watching",
        "sec_libraries" to "Libraries",
        "sec_similar" to "More Like This",
        "sec_cast" to "Cast & Crew",
        "cast_more" to "All (%d)",
        "role_director" to "Director",
        "sec_seasons" to "Seasons",
        "sec_episodes" to "Episodes",
        "sort_date_added" to "Date Added",
        "sort_year" to "Year",
        "sort_rating" to "Rating",
        "sort_name" to "Title",
        "sort_random" to "Random",
        "year_all" to "All Years",
        "year_recent3" to "Last 3y",
        "year_2020s" to "2020s",
        "year_2010s" to "2010s",
        "year_2000s" to "2000s",
        "year_1990s" to "1990s",
        "year_pre1990" to "≤1989",
        "genre_all" to "All Genres",
        "view_grid" to "Grid",
        "view_list" to "List",
        "btn_play" to "▶ Play Now",
        "btn_resume" to "▶ Resume",
        "btn_fav_on" to "♥ Favorited",
        "btn_fav_off" to "♡ Favorite",
        "lbl_source" to "Source",
        "lbl_audio" to "Audio",
        "lbl_subtitle" to "Subtitle",
        "default_track" to "Default",
        "none_track" to "None",
        "sub_off" to "Off",
        "tag_external" to "[Ext]",
        "login_title" to "Connect Emby / Jellyfin Server",
        "login_url" to "Server URL (e.g. https://emby.example.com)",
        "login_user" to "Username",
        "login_pass" to "Password",
        "login_alias" to "Alias (Optional)",
        "login_ua" to "Custom User-Agent (Optional)",
        "login_submit" to "Sign In & Save",
        "login_cancel" to "Back",
        "search_hint" to "Type keywords and press Search",
        "search_btn" to "Search",
        "empty" to "Nothing here yet",
        "loading" to "Loading...",
        "settings_title" to "Settings",
        "sec_servers" to "Servers",
        "sec_general" to "General",
        "sec_about" to "About",
        "add_server" to "+ Add Server",
        "active_tag" to " [Active]",
        "delete_btn" to "Delete",
        "setting_lang" to "Language / 语言",
        "setting_autoplay" to "Auto-Play Next Episode",
        "setting_clear_cache" to "Clear Local Cache (API + Posters)",
        "cache_cleared" to "Cache cleared",
        "on" to "On",
        "off" to "Off",
        "version_label" to "Version",
        "github_label" to "GitHub",
        "next_up_title" to "Up Next",
        "next_up_countdown" to "Starting in %ds...",
        "next_up_play_now" to "▶ Play Now",
        "next_up_cancel" to "Cancel",
        "player_hint" to "←/→ Seek ±15s  •  OK Pause/HUD  •  ↑/↓ Toggle HUD  •  Back Return",
        "hud_buffering" to "Buffering",
        "hud_buffered" to "Buffered +%ds",
        "ep_count" to "%d eps",
        "btn_pause" to "⏸ Pause",
        "btn_play_short" to "▶ Play"
    )
}
