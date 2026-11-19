package org.bop.dictation.engine

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FormattingProfileManagerTest {

    @Test
    fun testPackageResolution() {
        assertThat(FormattingProfileManager.resolveDefaultProfile("com.slack")).isEqualTo(FormattingProfile.CHAT)
        assertThat(FormattingProfileManager.resolveDefaultProfile("org.telegram.messenger")).isEqualTo(FormattingProfile.CHAT)
        assertThat(FormattingProfileManager.resolveDefaultProfile("com.whatsapp")).isEqualTo(FormattingProfile.CHAT)

        assertThat(FormattingProfileManager.resolveDefaultProfile("com.google.android.gm")).isEqualTo(FormattingProfile.FORMAL)
        assertThat(FormattingProfileManager.resolveDefaultProfile("com.microsoft.office.outlook")).isEqualTo(FormattingProfile.FORMAL)

        assertThat(FormattingProfileManager.resolveDefaultProfile("com.termux")).isEqualTo(FormattingProfile.CODE)
        assertThat(FormattingProfileManager.resolveDefaultProfile("com.github.android")).isEqualTo(FormattingProfile.CODE)

        assertThat(FormattingProfileManager.resolveDefaultProfile("md.obsidian")).isEqualTo(FormattingProfile.NOTES)
        assertThat(FormattingProfileManager.resolveDefaultProfile("com.notion.id")).isEqualTo(FormattingProfile.NOTES)

        assertThat(FormattingProfileManager.resolveDefaultProfile("com.unknown.app")).isEqualTo(FormattingProfile.FORMAL)
        assertThat(FormattingProfileManager.resolveDefaultProfile(null)).isEqualTo(FormattingProfile.FORMAL)
    }

    @Test
    fun testChatProfileFormatting() {
        val input = "See you tomorrow."
        val output = FormattingProfileManager.applyProfile(input, FormattingProfile.CHAT)
        assertThat(output).isEqualTo("See you tomorrow")
    }

    @Test
    fun testFormalProfileFormatting() {
        val input = "Please review the attached quarterly summary"
        val output = FormattingProfileManager.applyProfile(input, FormattingProfile.FORMAL)
        assertThat(output).isEqualTo("Please review the attached quarterly summary.")
    }

    @Test
    fun testCodeProfileFormatting() {
        val input = "let x arrow result double equals 10"
        val output = FormattingProfileManager.applyProfile(input, FormattingProfile.CODE)
        assertThat(output).isEqualTo("let x -> result == 10")
    }

    @Test
    fun testNotesProfileFormatting() {
        val input = "bullet buy groceries bullet send email"
        val output = FormattingProfileManager.applyProfile(input, FormattingProfile.NOTES)
        assertThat(output).isEqualTo("- buy groceries\n- send email")
    }

    @Test
    fun testProfileNextCycle() {
        var profile = FormattingProfile.CHAT
        profile = profile.next()
        assertThat(profile).isEqualTo(FormattingProfile.FORMAL)
        profile = profile.next()
        assertThat(profile).isEqualTo(FormattingProfile.CODE)
        profile = profile.next()
        assertThat(profile).isEqualTo(FormattingProfile.NOTES)
        profile = profile.next()
        assertThat(profile).isEqualTo(FormattingProfile.CHAT)
    }
}
