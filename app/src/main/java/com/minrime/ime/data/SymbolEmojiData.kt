package com.minrime.ime.data

import androidx.annotation.StringRes
import com.minrime.ime.R

data class SymbolCategory(
    val id: String,
    @StringRes val titleRes: Int,
    val symbols: List<String>,
)

data class EmojiCategory(
    val id: String,
    @StringRes val titleRes: Int,
    val emojis: List<String>,
)

object SymbolEmojiData {

    const val SYMBOL_COMMON_ID = "common"

    val NUMBER_SIDE_SYMBOLS: List<String> = listOf(
        "+", "-", "×", "/", ":", "@", "#", "%", "=", "(", ")", "_", "$", "￥",
    )

    // Minimal starter fallback for Common before the user builds up their own symbol history.
    val DEFAULT_COMMON_SYMBOLS: List<String> = listOf(
        "，", "。", "？", "！", "、", "：", "；", "……",
        "（", "）", "【", "】", "《", "》", "—", "~",
    )

    // Curated starter set for the always-visible Frequent emoji tab.
    val DEFAULT_FREQUENT_EMOJIS: List<String> = listOf(
        "😂", "❤️", "👍", "😊", "😭", "🙏", "🔥", "🎉",
        "👌", "🤔", "😅", "🤣", "😍", "👏", "💪", "✨",
        "😎", "🥺", "🥳", "💯", "🤝", "👀", "🙌", "☕",
        "😁", "😄", "✅", "🚀",
    )

    // Category order: Common, Chinese, English, Brackets (right after English), URL, Math, Email.
    val SYMBOL_CATEGORIES: List<SymbolCategory> = listOf(
        SymbolCategory(
            id = SYMBOL_COMMON_ID,
            titleRes = R.string.sym_cat_common,
            symbols = DEFAULT_COMMON_SYMBOLS,
        ),
        SymbolCategory(
            id = "zh",
            titleRes = R.string.sym_cat_zh,
            symbols = listOf(
                "，", "。", "、", "；", "：", "？", "！", "“",
                "”", "‘", "’", "（", "）", "【", "】", "《",
                "》", "「", "」", "『", "』", "—", "……", "·",
                "～", "￥", "〈", "〉", "〔", "〕", "％", "＋",
            ),
        ),
        SymbolCategory(
            id = "en",
            titleRes = R.string.sym_cat_en,
            symbols = listOf(
                ",", ".", "?", "!", ":", ";", "'", "\"",
                "(", ")", "[", "]", "{", "}", "-", "_",
                "/", "\\", "|", "~", "`", "@", "#", "$",
                "%", "^", "&", "*", "+", "=", "<", ">",
            ),
        ),
        SymbolCategory(
            id = "brackets",
            titleRes = R.string.sym_cat_brackets,
            symbols = listOf(
                "()", "（）", "[]", "【】", "{}", "《》", "<>", "「」",
                "『』", "\"\"", "“”", "''", "‘’", "〔〕", "〈〉", "〖〗",
            ),
        ),
        SymbolCategory(
            id = "url",
            titleRes = R.string.sym_cat_url,
            symbols = listOf(
                "https://", "http://", "www.", ".com", ".cn", ".org", ".net", ".io",
                ".dev", ".app", ".edu", ".gov", "/", ":", "?", "&",
                "=", "#", "%", "-", "_", ".", "~", "localhost:",
            ),
        ),
        SymbolCategory(
            id = "math",
            titleRes = R.string.sym_cat_math,
            symbols = listOf(
                "+", "-", "×", "÷", "=", "≠", "≈", "≤",
                "≥", "<", ">", "±", "∞", "√", "∑", "∏",
                "∫", "π", "°", "‰", "%", "^", "²", "³",
                "½", "¼", "¾", "∈", "∉", "∪", "∩", "→",
            ),
        ),
        SymbolCategory(
            id = "email",
            titleRes = R.string.sym_cat_email,
            symbols = listOf(
                "@gmail.com", "@qq.com", "@163.com", "@126.com",
                "@outlook.com", "@icloud.com", "@foxmail.com", "@hotmail.com",
                "@proton.me", "@yahoo.com", "@", ".com",
                ".cn", ".edu.cn", ".org", "_",
            ),
        ),
    )

    val EMOJI_CATEGORIES: List<EmojiCategory> = listOf(
        EmojiCategory(
            id = "smileys",
            titleRes = R.string.emoji_cat_smileys,
            emojis = listOf(
                "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂",
                "🙂", "😉", "😊", "😇", "🥰", "😍", "🤩", "😘",
                "😋", "😛", "😜", "🤪", "🤨", "🧐", "🤓", "😎",
                "🥳", "😏", "😒", "😞", "😔", "😟", "😕", "🙁",
                "😣", "😖", "😫", "😩", "🥺", "😢", "😭", "😤",
                "😠", "😡", "🤬", "🤯", "😳", "🥵", "🥶", "😱",
                "😨", "😰", "🤗", "🤔", "🤭", "🤫", "🤥", "😶",
                "😐", "😑", "😬", "🙄", "😴", "🤤", "😷", "🤒",
            ),
        ),
        EmojiCategory(
            id = "people",
            titleRes = R.string.emoji_cat_people,
            emojis = listOf(
                "👋", "🤚", "🖐️", "✋", "👌", "🤌", "🤏", "✌️",
                "🤞", "🤟", "🤘", "🤙", "👈", "👉", "👆", "👇",
                "☝️", "👍", "👎", "✊", "👊", "🤛", "🤜", "👏",
                "🙌", "👐", "🤲", "🤝", "🙏", "✍️", "💪", "🫡",
                "🫶", "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤",
                "🤍", "💔", "❤️‍🔥", "💕", "💖", "💯", "💢", "💥",
            ),
        ),
        EmojiCategory(
            id = "nature",
            titleRes = R.string.emoji_cat_nature,
            emojis = listOf(
                "🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼",
                "🐨", "🐯", "🦁", "🐮", "🐷", "🐸", "🐵", "🐔",
                "🐧", "🐦", "🦆", "🦅", "🦉", "🐝", "🦋", "🐢",
                "🌸", "🌺", "🌻", "🌹", "🌷", "🌱", "🌲", "🌳",
                "🍀", "🍁", "🍂", "☀️", "🌤️", "⛅", "🌧️", "⛈️",
                "🌩️", "❄️", "🌈", "🔥", "💧", "🌊", "⭐", "🌙",
            ),
        ),
        EmojiCategory(
            id = "food",
            titleRes = R.string.emoji_cat_food,
            emojis = listOf(
                "🍎", "🍐", "🍊", "🍋", "🍌", "🍉", "🍇", "🍓",
                "🫐", "🍒", "🍑", "🥭", "🍍", "🥑", "🍅", "🌽",
                "🍞", "🥐", "🥖", "🧀", "🥚", "🥓", "🍔", "🍟",
                "🍕", "🌭", "🥪", "🌮", "🍜", "🍝", "🍛", "🍣",
                "🍱", "🥟", "🍚", "🍙", "🍦", "🍰", "🎂", "🍫",
                "☕", "🍵", "🧋", "🍺", "🍻", "🥂", "🍷", "🥤",
            ),
        ),
        EmojiCategory(
            id = "travel",
            titleRes = R.string.emoji_cat_travel,
            emojis = listOf(
                "🚗", "🚕", "🚙", "🚌", "🚎", "🏎️", "🚓", "🚑",
                "🚒", "🚐", "🚲", "🛵", "🏍️", "🚄", "🚅", "🚇",
                "✈️", "🚀", "🛸", "⛵", "🚢", "🏠", "🏢", "🏥",
                "🏫", "🏦", "🏨", "🏪", "🗼", "🗽", "⛰️", "🏖️",
                "⚽", "🏀", "🏈", "⚾", "🎾", "🏐", "🏓", "🏸",
                "🎮", "🎯", "🎲", "🎵", "🎶", "🎬", "🎨", "🏆",
            ),
        ),
        EmojiCategory(
            id = "objects",
            titleRes = R.string.emoji_cat_objects,
            emojis = listOf(
                "📱", "💻", "⌨️", "🖥️", "🖨️", "🖱️", "💾", "💿",
                "📷", "📹", "🎥", "📞", "☎️", "📺", "📻", "⏰",
                "⏱️", "🔋", "🔌", "💡", "🔦", "🕯️", "💵", "💳",
                "📦", "✉️", "📧", "📝", "📁", "📂", "📅", "📆",
                "📌", "📍", "📎", "✂️", "🔒", "🔓", "🔑", "🔨",
                "🔧", "⚙️", "🔗", "💊", "🎁", "🎈", "🎉", "🎊",
            ),
        ),
        EmojiCategory(
            id = "symbols",
            titleRes = R.string.emoji_cat_symbols,
            emojis = listOf(
                "✅", "❌", "⭕", "❗", "❓", "‼️", "⁉️", "⚠️",
                "🚫", "⛔", "♻️", "✳️", "✴️", "❇️", "✨", "⚡",
                "➡️", "⬅️", "⬆️", "⬇️", "↗️", "↘️", "↙️", "↖️",
                "↕️", "↔️", "🔄", "🔀", "🔁", "▶️", "⏸️", "⏹️",
                "1️⃣", "2️⃣", "3️⃣", "4️⃣", "5️⃣", "6️⃣", "7️⃣", "8️⃣",
                "9️⃣", "0️⃣", "#️⃣", "*️⃣", "➕", "➖", "✖️", "➗",
            ),
        ),
    )
}
