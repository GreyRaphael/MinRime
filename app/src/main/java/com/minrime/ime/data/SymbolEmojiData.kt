package com.minrime.ime.data

import androidx.annotation.StringRes
import com.minrime.ime.R

data class SymbolCategory(
    @StringRes val titleRes: Int,
    val symbols: List<String>,
)

data class EmojiCategory(
    val id: String,
    @StringRes val titleRes: Int,
    val emojis: List<String>,
)

object SymbolEmojiData {

    val NUMBER_SIDE_SYMBOLS: List<String> = listOf(
        "+", "-", "×", "/", ":", "@", "#", "%", "=", "(", ")", "_", "$", "￥",
    )

    val SYMBOL_CATEGORIES: List<SymbolCategory> = listOf(
        SymbolCategory(
            R.string.sym_cat_common,
            listOf(
                ",", ".", "?", "!", ":", ";", "'", "\"",
                "-", "_", "/", "@", "#", "$", "%", "&",
                "，", "。", "？", "！", "、", "：", "；", "……",
                "（", "）", "【", "】", "《", "》", "—", "~",
            ),
        ),
        SymbolCategory(
            R.string.sym_cat_zh,
            listOf(
                "，", "。", "、", "；", "：", "？", "！", "“",
                "”", "‘", "’", "（", "）", "【", "】", "《",
                "》", "「", "」", "『", "』", "—", "……", "·",
                "～", "￥", "〈", "〉", "〔", "〕", "％", "＋",
            ),
        ),
        SymbolCategory(
            R.string.sym_cat_en,
            listOf(
                ",", ".", "?", "!", ":", ";", "'", "\"",
                "(", ")", "[", "]", "{", "}", "-", "_",
                "/", "\\", "|", "~", "`", "@", "#", "$",
                "%", "^", "&", "*", "+", "=", "<", ">",
            ),
        ),
        SymbolCategory(
            R.string.sym_cat_url,
            listOf(
                "https://", "http://", "www.", ".com", ".cn", ".org", ".net", ".io",
                ".dev", ".app", ".edu", ".gov", "/", ":", "?", "&",
                "=", "#", "%", "-", "_", ".", "~", "localhost:",
            ),
        ),
        SymbolCategory(
            R.string.sym_cat_math,
            listOf(
                "+", "-", "×", "÷", "=", "≠", "≈", "≤",
                "≥", "<", ">", "±", "∞", "√", "∑", "∏",
                "∫", "π", "°", "‰", "%", "^", "²", "³",
                "½", "¼", "¾", "∈", "∉", "∪", "∩", "→",
            ),
        ),
        SymbolCategory(
            R.string.sym_cat_email,
            listOf(
                "@gmail.com", "@qq.com", "@163.com", "@126.com",
                "@outlook.com", "@icloud.com", "@foxmail.com", "@hotmail.com",
                "@proton.me", "@yahoo.com", "@", ".com",
                ".cn", ".edu.cn", ".org", "_",
            ),
        ),
        SymbolCategory(
            R.string.sym_cat_brackets,
            listOf(
                "()", "（）", "[]", "【】", "{}", "《》", "<>", "「」",
                "『』", "\"\"", "“”", "''", "‘’", "〔〕", "〈〉", "〖〗",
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
