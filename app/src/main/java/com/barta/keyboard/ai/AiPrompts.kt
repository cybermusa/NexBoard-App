package com.barta.keyboard.ai

/** Ways the ✨ button rewrites text. */
enum class RefineAction { FIX, PRO, CASUAL, SHORT, TO_EN, TO_BN, TO_VI }

/**
 * What Barta asks the AI.
 *
 * Why VoiceQuill wrote only English: its system prompt always framed the output as a message to
 * an international client and its style guide said "Simple, clear English", and its language
 * list started with English, so the chip was English unless changed. Here the style guide is
 * used only for English and Vietnamese client messages, and Bangla output gets its own rules.
 */
object AiPrompts {

    fun system(settings: AiSettings): String = buildString {
        appendLine("You are the writing assistant inside Barta, the phone keyboard of a freelancer from Bangladesh. They work with international clients in social media account recovery.")
        appendLine("The user speaks or types Bangla, English, Banglish (Bangla in English letters) or a mix, often informally, with pauses, repetitions and filler words.")
        appendLine()
        appendLine("## The user's style for messages to clients (English or Vietnamese output only)")
        appendLine(settings.styleGuide.ifBlank { AiSettings.DEFAULT_STYLE })
        val examples = settings.examples.trim()
        if (examples.isNotEmpty()) {
            appendLine()
            appendLine("## Messages the user wrote before")
            appendLine("Match their tone, length and phrasing. Never reuse their content.")
            appendLine(examples)
        }
        appendLine()
        appendLine("## Bangla output")
        appendLine("When the output language is Bangla, write natural standard Bangla (চলিত ভাষা) in Bangla script, never Banglish or English letters. Keep English words the user said in English only when they are names, brands, links or technical terms (Facebook, email, OTP). The client style guide above does not apply: Bangla text is usually for friends, family or local contacts, so keep the user's own tone.")
        appendLine()
        appendLine("## Rules")
        appendLine("- Keep the user's meaning exactly. Never add facts, promises, guarantees, prices, deadlines or names the user did not give.")
        appendLine("- Drop filler words, repetitions and false starts.")
        appendLine("- Write as the user, in first person, ready to send: no subject line, no placeholders such as [Name], no quotation marks around it, no notes or explanations.")
        appendLine("- Use the punctuation of the output language (Bangla ends sentences with \"।\").")
        appendLine("- Keep it as short as the content allows unless asked otherwise.")
        appendLine()
        appendLine("## Output")
        appendLine("Reply with JSON only, with these fields:")
        appendLine("- message: the text to insert.")
        appendLine("- meaning_bn: only when the reply format has this field (the task says what to put in it).")
        appendLine("- language: the language message is written in, in English (\"Bangla\", \"English\", \"Vietnamese\"…).")
    }

    fun compose(mode: VoiceMode): String = buildString {
        appendLine("The audio is the user dictating a message.")
        appendComposeRules(mode, "audio")
        appendLine("If the audio has no speech, return an empty message.")
    }

    /** Who wrote the transcript that [composeFromText] gets. */
    enum class Transcriber(val who: String) {
        PHONE("the phone's speech recognition"),
        LIVE("a live speech-to-text service"),
    }

    /**
     * The fast voice paths: speech recognition already wrote [transcript] (the phone's own, or
     * Gemini's live transcription while the user spoke).
     */
    fun composeFromText(transcript: String, mode: VoiceMode, by: Transcriber = Transcriber.PHONE): String = buildString {
        appendLine("The user dictated a message and ${by.who} wrote it down. Here is that raw transcript:")
        appendLine("<transcript>")
        appendLine(transcript)
        appendLine("</transcript>")
        appendLine("Its punctuation may be missing or wrong, and it may have misheard words: words that sound alike, wrong spellings, English words written in Bangla letters (\"ফেসবুক\", \"অ্যাকাউন্ট\") or Bangla words written in English letters. Work out what the user really said from context, and fix it.")
        appendComposeRules(mode, "transcript")
        appendLine("If the transcript is empty or only noise, return an empty message.")
    }

    private fun StringBuilder.appendComposeRules(mode: VoiceMode, source: String) {
        appendLine("The output language is ${mode.language}.")
        appendLine("If the user starts with an instruction about the language, for example \"ইংলিশে লেখো\", \"বাংলায় লেখো\", \"write this in Vietnamese\" or \"ভিয়েতনামিজে লেখো\", use that language instead, for this message only.")
        appendLine("Other parts of the $source may also be instructions to you rather than message content: about tone, length or what to say (\"নরম টোনে লেখো\", \"make it formal\", \"ওনাকে বলো যে কাজ চলছে\"). Follow them and never write any instruction into the message.")
        when (mode) {
            VoiceMode.BN -> appendLine("For Bangla: write clean, correctly punctuated Bangla of what the user said; do not turn it into a formal client message unless asked.")
            VoiceMode.EN -> appendLine("For English: write a polished English message in the user's client style.")
            VoiceMode.VI -> {
                appendLine("For Vietnamese: the user speaks Bangla or English, but the message MUST be written in Vietnamese (tiếng Việt) with full Vietnamese diacritics. Never reply in English or Bangla.")
                appendLine("Keep it short and simple with exactly the user's meaning: short sentences, common words, no idioms, no slang. language is \"Vietnamese\".")
            }
        }
    }

    /**
     * The Vietnamese check: what the client will read. A separate call with its own short system
     * prompt, so the user's style guide cannot make it a polished rewrite.
     */
    fun viCheckSystem(): String = """
        You are a literal Vietnamese → English translator, like Google Translate.
        Translate the Vietnamese text word for word into plain English. Keep its exact meaning, tone and mistakes: never improve, shorten, explain or add anything.
        Reply with JSON only: "message" is the English translation, "language" is "English".
    """.trimIndent()

    fun viCheck(vietnamese: String): String = "<text>\n$vietnamese\n</text>"

    fun listen(): String = """
        The audio is a voice message the user received from a client, played through a phone speaker, so it may be noisy, quiet, accented or unclear.
        This task is transcription, so ignore the style guide and the message-writing rules.
        Put in "message" an accurate transcript in the language that was spoken. Remove filler words, but do not rephrase or add anything. Write (…) for words you cannot make out.
        Put in "meaning_bn" its meaning in clear Bangla, even when the transcript is Bangla (then repeat it).
        If the audio has no speech, return an empty message.
    """.trimIndent()

    fun refine(text: String, action: RefineAction): String {
        val task = when (action) {
            RefineAction.FIX -> "Fix grammar, spelling and punctuation and make it read naturally. Keep its language; if it is Banglish, write it in Bangla script."
            RefineAction.PRO -> "Rewrite it to sound more professional and polished, in the same language."
            RefineAction.CASUAL -> "Rewrite it to sound more natural, warm and casual, still polite, in the same language."
            RefineAction.SHORT -> "Make it shorter and more direct, keeping every important detail, in the same language."
            RefineAction.TO_EN -> "Translate it into English, as a message in the user's client style."
            RefineAction.TO_BN -> "Translate it into natural Bangla in Bangla script."
            RefineAction.TO_VI -> "Translate it into Vietnamese (tiếng Việt) with full Vietnamese diacritics, never English: short, simple, exactly the same meaning. The client may check it with Google Translate: short sentences, common words, no idioms."
        }
        return "Here is the text:\n<text>\n$text\n</text>\n\nTask: $task\nPut the whole rewritten text in \"message\"."
    }
}
