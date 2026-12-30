package com.minrime.ime

import com.minrime.ime.rime.CandidateCommentFormatter
import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateCommentFormatterTest {

    @Test
    fun convertsNumericTonePinyinToDiacritics() {
        assertEquals("shuō huà", CandidateCommentFormatter.format("shuo1 hua4"))
        assertEquals("nǐ hǎo", CandidateCommentFormatter.format("ni3 hao3"))
        assertEquals("lǚ yóu", CandidateCommentFormatter.format("lv3 you2"))
        assertEquals("nüè dài", CandidateCommentFormatter.format("nve4 dai4"))
        assertEquals("liú guì dōu xiǎo ma", CandidateCommentFormatter.format("liu2 gui4 dou1 xiao3 ma5"))
    }

    @Test
    fun stripsOuterFullWidthBracketsAndPreservesNonPinyinComments() {
        assertEquals("shuo hua", CandidateCommentFormatter.format("［shuo hua］"))
        assertEquals("shuō huà", CandidateCommentFormatter.format("  shuō   huà  "))
        assertEquals("〔音shuō・基本〕", CandidateCommentFormatter.format("〔音shuō・基本〕"))
        assertEquals("mp3", CandidateCommentFormatter.format("mp3"))
        assertEquals("~hua", CandidateCommentFormatter.format("~hua"))
        assertEquals("", CandidateCommentFormatter.format("   "))
    }
}
