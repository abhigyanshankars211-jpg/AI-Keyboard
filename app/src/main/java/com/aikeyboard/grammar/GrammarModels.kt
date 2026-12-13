package com.aikeyboard.grammar

enum class TextLanguage { ENGLISH, HINDI, HINGLISH, MIXED, UNKNOWN }

data class GrammarIssue(
    val start: Int,
    val end: Int,
    val original: String,
    val replacement: String,
    val ruleId: String,
    val confidence: Float
)

data class GrammarResult(
    val original: String,
    val corrected: String,
    val language: TextLanguage,
    val issues: List<GrammarIssue>,
    val shouldAutoApply: Boolean
)
