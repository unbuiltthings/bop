package org.bop.dictation.engine

import java.util.Locale

enum class FormattingProfile(
    val id: String,
    val displayName: String,
    val badgeLabel: String,
    val iconEmoji: String
) {
    CHAT("chat", "Casual Chat", "Chat", "💬"),
    FORMAL("formal", "Formal & Business", "Formal", "💼"),
    CODE("code", "Developer & Code", "Code", "💻"),
    NOTES("notes", "Notes & Markdown", "Notes", "📝");

    fun next(): FormattingProfile = when (this) {
        CHAT -> FORMAL
        FORMAL -> CODE
        CODE -> NOTES
        NOTES -> CHAT
    }
}

object FormattingProfileManager {

    private val CHAT_PACKAGES = setOf(
        "com.slack",
        "org.telegram.messenger",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.discord",
        "com.google.android.apps.messaging",
        "com.facebook.orca",
        "com.viber.voip",
        "com.tencent.mm",
        "jp.naver.line.android",
        "com.skype.raider",
        "com.microsoft.teams"
    )

    private val FORMAL_PACKAGES = setOf(
        "com.google.android.gm",
        "com.microsoft.office.outlook",
        "com.microsoft.office.word",
        "com.google.android.apps.docs",
        "com.google.android.apps.docs.editors.docs",
        "com.linkedin.android",
        "com.superhuman.mail",
        "ch.protonmail.android"
    )

    private val CODE_PACKAGES = setOf(
        "com.termux",
        "com.github.android",
        "io.spck",
        "com.foxdebug.acode",
        "com.aide.ui",
        "bin.mt.plus",
        "com.rhmsoft.edit"
    )

    private val NOTES_PACKAGES = setOf(
        "md.obsidian",
        "com.notion.id",
        "com.google.android.keep",
        "com.automattic.simplenote",
        "com.craft.craftdocs",
        "com.logseq.app",
        "net.cozic.joplin"
    )

    /**
     * Resolves the default formatting profile based purely on the target application package name,
     * adhering to ADR 0008 (zero document scraping).
     */
    fun resolveDefaultProfile(packageName: String?): FormattingProfile {
        if (packageName.isNullOrBlank()) return FormattingProfile.FORMAL

        val pkg = packageName.lowercase(Locale.ROOT)
        return when {
            CHAT_PACKAGES.any { pkg.contains(it) } -> FormattingProfile.CHAT
            FORMAL_PACKAGES.any { pkg.contains(it) } -> FormattingProfile.FORMAL
            CODE_PACKAGES.any { pkg.contains(it) } -> FormattingProfile.CODE
            NOTES_PACKAGES.any { pkg.contains(it) } -> FormattingProfile.NOTES
            pkg.contains("mail") || pkg.contains("email") || pkg.contains("office") -> FormattingProfile.FORMAL
            pkg.contains("chat") || pkg.contains("message") || pkg.contains("sms") -> FormattingProfile.CHAT
            pkg.contains("note") || pkg.contains("memo") -> FormattingProfile.NOTES
            pkg.contains("terminal") || pkg.contains("code") || pkg.contains("ide") -> FormattingProfile.CODE
            else -> FormattingProfile.FORMAL
        }
    }

    /**
     * Applies the profile's formatting rules to the parsed voice text.
     */
    fun applyProfile(text: String, profile: FormattingProfile): String {
        if (text.isBlank()) return text

        return when (profile) {
            FormattingProfile.CHAT -> {
                // In casual chat: drop trailing period on single-sentence utterances (e.g. "Sounds good" vs "Sounds good.")
                if (!text.contains('\n') && text.endsWith('.') && text.count { it == '.' } == 1) {
                    text.removeSuffix(".")
                } else {
                    text
                }
            }
            FormattingProfile.FORMAL -> {
                // Ensure sentence ends with proper terminal punctuation
                val trimmed = text.trim()
                if (trimmed.isNotEmpty() && !trimmed.endsWith('.') && !trimmed.endsWith('?') && !trimmed.endsWith('!')) {
                    "$trimmed."
                } else {
                    trimmed
                }
            }
            FormattingProfile.CODE -> {
                // Code profile: replace common verbal programming symbols
                var formatted = text
                    .replace(Regex("(?i)\\b(arrow|right arrow)\\b"), "->")
                    .replace(Regex("(?i)\\b(fat arrow|goes to)\\b"), "=>")
                    .replace(Regex("(?i)\\b(double equals|is equal to)\\b"), "==")
                    .replace(Regex("(?i)\\b(triple equals)\\b"), "===")
                    .replace(Regex("(?i)\\b(not equal|not equals)\\b"), "!=")
                    .replace(Regex("(?i)\\b(plus equals)\\b"), "+=")
                    .replace(Regex("(?i)\\b(minus equals)\\b"), "-=")
                // In terminal/code, do not auto-append trailing periods
                formatted.trim()
            }
            FormattingProfile.NOTES -> {
                // Notes profile: convert bullet point keywords to markdown lists
                var formatted = text
                    .replace(Regex("(?i)[ \\t]*\\b(bullet point|bullet)\\b[ \\t]*"), "\n- ")
                    .replace(Regex("(?i)[ \\t]*\\b(check box|todo item)\\b[ \\t]*"), "\n- [ ] ")
                    .replace(Regex("[ \\t]+\\n"), "\n")
                    .trim()
                formatted.removePrefix("\n").trim()
            }
        }
    }
}
