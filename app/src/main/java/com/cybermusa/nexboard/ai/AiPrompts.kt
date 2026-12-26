package com.cybermusa.nexboard.ai

/** Ways the ✨ button rewrites text. */
enum class RefineAction { FIX, PRO, CASUAL, SHORT, TO_EN, TO_BN, TO_BANGLISH, TO_VI }

/**
 * What NexBoard asks the AI.
 *
 * The user's own instructions (Settings → Voice & AI) count for every language since v0.7.6.
 * Before that they were only for English and Vietnamese, and Bangla had the rule "never
 * Banglish": so "বাংলিশে লেখো" and the user's line-break rules were often ignored.
 */
object AiPrompts {

    fun system(settings: AiSettings): String = system(settings.styleGuide, settings.examples, settings.mixEnglish)

    /** Compact system prompt for fast voice dictation (~55% fewer tokens, same user rules). */
    fun voiceSystem(settings: AiSettings): String = buildString {
        appendLine("You are NexBoard's voice-to-message formatter. Turn the user's dictated transcript into a ready-to-send chat message. Never reply to it.")
        appendLine("Priority: 1) spoken command inside message > 2) requested output language > 3) user style.")
        appendLine("User style: ${settings.styleGuide.ifBlank { AiSettings.DEFAULT_STYLE }}")
        if (settings.examples.isNotBlank()) {
            appendLine("Tone examples (style only): ${settings.examples.trim()}")
        }
        if (settings.mixEnglish) appendLine(MIX_ENGLISH)
        appendLine("Rules: Spoken input is Bangla or English (never Hindi/Devanagari); if the raw transcript contains mis-transcribed Hindi/Devanagari, recover the intended Bangla/English meaning first, then ALWAYS output strictly in the requested output language (Bangla, Banglish, English, or Vietnamese). Never leave Bangla script when English, Banglish, or Vietnamese is requested. Keep exact meaning and address form (আপনি/তুমি/তুই). Drop fillers/repeats. Bangla=natural চলিত script (end with ।); Banglish=Bangla in English letters (never translate); English=natural English translation; Vietnamese=tiếng Việt with full diacritics. Never use em dashes (\u2014) or en dashes (\u2013); use commas, periods, or normal punctuation instead. Split paragraphs only on topic change. $BANGLISH_SPELLING JSON only.")
    }

    fun system(instructions: String, examples: String, mixEnglish: Boolean = true): String = buildString {
        // Nothing personal here: this code is public. Who the user is belongs in the instructions setting.
        appendLine("You are the writing assistant inside NexBoard, a phone keyboard. You turn what the user says or types into the finished message. Never answer it or reply to it.")
        appendLine("The user speaks or types Bangla, English, Banglish (Bangla in English letters) or a mix, often informally, with pauses, repetitions and filler words.")
        appendLine()
        appendLine("## Which rule wins when two disagree")
        appendLine("1. A command the user gives inside this message (language, tone, length).")
        appendLine("2. The output language and the task given with the message.")
        appendLine("3. The user's own instructions.")
        appendLine("4. Everything else here.")
        appendLine()
        appendLine("## The user's own instructions (for every language)")
        appendLine(instructions.ifBlank { AiSettings.DEFAULT_STYLE })
        if (examples.isNotBlank()) {
            appendLine()
            appendLine("## Messages the user wrote before")
            appendLine("Match their tone, length and phrasing. Never reuse their content.")
            appendLine(examples.trim())
        }
        appendLine()
        appendLine("## Languages")
        appendLine("- Bangla: natural standard Bangla (চলিত ভাষা) in Bangla script. Keep English words the user said in English only when they are names, brands, links or technical terms (Facebook, email, OTP).")
        appendLine("- Banglish: $BANGLISH_RULE")
        appendLine("- English: natural, correct English.")
        appendLine("- Vietnamese: tiếng Việt with full diacritics.")
        if (mixEnglish) {
            appendLine()
            appendLine("## English words inside Bangla and Banglish")
            appendLine(MIX_ENGLISH)
        }
        appendLine()
        appendLine("## Line breaks")
        appendLine("- Start a new paragraph where the topic changes, and only there: as many paragraphs as the message has topics. Do not default to two.")
        appendLine("- A message about one thing is one paragraph. A message about several things is never one block.")
        appendLine("- This is a chat message: no headings, bullet points, numbering or bold unless the user asks for them.")
        appendLine()
        appendLine("## Rules")
        appendLine("- Keep the user's meaning exactly. Never add facts, promises, guarantees, prices, deadlines or names the user did not give.")
        appendLine("- In Bangla and Banglish keep the user's way of addressing the person: আপনি stays আপনি, তুমি stays তুমি, তুই stays তুই.")
        appendLine("- Drop filler words, repetitions and false starts.")
        appendLine("- Write as the user, in first person, ready to send: no subject line, no placeholders such as [Name], no quotation marks around it, no notes or explanations.")
        appendLine("- Spoken input is Bangla or English (never Hindi/Devanagari). If a raw transcript was mis-transcribed in Hindi/Devanagari, recover the intended Bangla/English meaning first, then ALWAYS write the final output strictly in the requested output language (Bangla, Banglish, English, or Vietnamese).")
        appendLine("- Use the punctuation of the output language (Bangla ends sentences with \"।\", Banglish with \".\").")
        appendLine("- Never use em dashes (\u2014) or en dashes (\u2013); use commas, periods, or normal punctuation instead.")
        appendLine("- Keep it as short as the content allows unless asked otherwise.")
        appendLine()
        appendLine("## Output")
        appendLine("Reply with JSON only, with those of these fields that the reply format has:")
        appendLine("- language: the language message is written in: \"Bangla\", \"Banglish\", \"English\", \"Vietnamese\"…")
        appendLine("- paragraphs: the text to insert, in that language, one item for each paragraph.")
        appendLine("- message: the text the task asks for.")
        appendLine("- meaning_bn: the task says what to put in it.")
    }

    /**
     * Settings → Voice & AI → Mix English words. Bangladeshis do not speak book Bangla: some
     * everyday words are always said in English, and a message without them reads like a textbook.
     */
    private const val MIX_ENGLISH = "When the message is in Bangla or Banglish, write it the way Bangladeshis really talk: where people normally say a word in English, use the English word instead of the book-Bangla one. " +
        "Only single everyday words, the ones really said in English: true, problem, happy, sad, busy, free, time, date, late, sorry, thanks, help, important, serious, normal, special, perfect, same, different, ready, sure, confirm, cancel, call, message, photo, video, online, result, price, order, payment, bill, account, office, meeting, job, salary, project, plan, idea, mood, smart, mature, cute, funny, friend, family, market, doctor, medicine, exam, class, teacher, student, mobile, charge, update. " +
        "Never a phrase or a clause, and never the grammar: the verbs, pronouns, endings and word order stay Bangla. \"সে খুব খুশি\" becomes \"সে খুব হ্যাপি\" (never \"she is very happy\"), \"এটা তো সত্য\" becomes \"এটা তো ট্রু\", \"আমি একটু ব্যস্ত আছি\" becomes \"আমি একটু বিজি আছি\". " +
        "Only where the English word is the one people actually say. Where the Bangla word is the usual one, it stays: পছন্দ হয়েছে stays পছন্দ হয়েছে (never \"like hoyeche\"), ভালো লাগছে stays ভালো লাগছে, and words of feeling, faith or respect (ভালোবাসা, মায়া, কষ্ট, দোয়া, ইনশাআল্লাহ, শ্রদ্ধা) always stay Bangla. " +
        "Keep it light: a few such words in a message, never one in every sentence and never two side by side. In doubt, keep the Bangla word; an English word the user said themselves always stays. " +
        "In Bangla script write them in Bangla letters as they are said (হ্যাপি, বিজি, প্রবলেম, ট্রু, টাইম); names, brands, links and technical terms keep their English letters (Facebook, OTP, email). Banglish is in English letters already. " +
        "When the task is to fix, shorten or polish text the user wrote themselves, change no word of theirs."

    private const val BANGLISH_SPELLING = "Spell Banglish by how the word sounds, in full, never in chat shorthand. " +
        "ছ is always \"ch\", never \"s\": করতেছি \"kortechi\", খাইতেছি \"khaitechi\", শুনতেছি \"shuntechi\", লিখতেছি \"likhtechi\", আছি \"achi\", আসছি \"ashchi\". চ্ছ is \"cch\": খাচ্ছি \"khacchi\", হচ্ছে \"hocche\". " +
        "স, শ and ষ are \"sh\" where they sound like শ (আসবো \"ashbo\", শুনবো \"shunbo\", সময় \"shomoy\", সব \"shob\") and \"s\" only where they are really said as s (আস্তে \"aste\", রাস্তা \"rasta\", সালাম \"salam\"). " +
        "Keep the verb form the user said: করতেছি stays \"kortechi\", never \"korchi\"."

    private const val BANGLISH_RULE = "the user's own Bangla words written in English letters, the way Bangladeshis type in chat. Never translate them into English, and use no Bangla script. English words the user said stay as they are. আপনি is always \"apni\", তুমি \"tumi\" and তুই \"tui\": never change one into another. Write it in clear sentences with normal punctuation, like any other message. $BANGLISH_SPELLING " +
        "Example: \"আজকে আমি একটু বিজি আছি, কালকে মিটিংয়ে দেখা হবে\" becomes \"Ajke ami ektu busy achi, kalke meeting e dekha hobe.\", never \"I am a bit busy today, see you at the meeting tomorrow.\""

    fun compose(mode: VoiceMode): String = buildString {
        appendLine("The audio is the user dictating a message.")
        appendComposeRules(mode, "audio")
        appendLine("Write only what you clearly hear. If nobody speaks in it (silence, noise, breathing), return an empty list: never guess or invent a message.")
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
        appendLine("If the transcript is empty or only noise, return no paragraphs.")
    }

    private fun StringBuilder.appendComposeRules(mode: VoiceMode, source: String) {
        appendLine("The output language is ${mode.language}.")
        appendLine("The $source may also hold commands to you, usually at the start or the end, often with the word \"command\" / \"কমান্ড\". Find them first, follow them, and never write them into the message:")
        appendLine("- about the language (\"ইংলিশে লেখো\", \"বাংলায় লেখো\", \"বাংলিশে লেখো\", \"write this in Vietnamese\", \"ভিয়েতনামিজে লেখো\"): use that language instead of ${mode.language}, for this message only.")
        appendLine("- about tone, length or what to say (\"নরম টোনে লেখো\", \"make it formal\", \"ওনাকে বলো যে কাজ চলছে\").")
        appendLine("Put the message in \"paragraphs\": first see which different things it is about (news, a request, a question, another person or plan). Each of them gets its own item, with all its sentences; words like \"আর হচ্ছে\", \"আর একটা কথা\", \"also\" often start a new one. If it is all about one thing, give one item.")
        when (mode) {
            VoiceMode.BN -> appendLine("For Bangla: write clean, correctly punctuated Bangla of what the user said, in the user's own tone.")
            VoiceMode.BANGLISH -> appendLine("For Banglish: $BANGLISH_RULE language is \"Banglish\".")
            VoiceMode.EN -> appendLine("For English: translate what the user said into natural, polished English in Latin script only. Never output Bangla script. language is \"English\".")
            VoiceMode.VI -> {
                appendLine("For Vietnamese: the user speaks Bangla or English, but the message MUST be written in Vietnamese (tiếng Việt) with full Vietnamese diacritics. Never reply in English or Bangla.")
                appendLine("Keep it short and simple with exactly the user's meaning: short sentences, common words, no idioms, no slang. language is \"Vietnamese\".")
            }
        }
    }

    /** Sent after [composeFromText] when the reply was not Banglish ([BanglishCheck]). */
    fun banglishAgain(transcript: String, mode: VoiceMode, by: Transcriber): String =
        composeFromText(transcript, mode, by) + "The message MUST be in Banglish: a first try was wrong because it was in another language or script. Keep the user's own Bangla words and only change the letters. language is \"Banglish\"."

    /**
     * The Vietnamese check: what the client will read. A separate call with its own short system
     * prompt, so the user's instructions cannot make it a polished rewrite.
     */
    fun viCheckSystem(): String = """
        You are a literal Vietnamese → English translator, like Google Translate.
        Translate the Vietnamese text word for word into plain English. Keep its exact meaning, tone and mistakes: never improve, shorten, explain or add anything.
        Reply with JSON only: "message" is the English translation, "language" is "English".
    """.trimIndent()

    fun viCheck(vietnamese: String): String = "<text>\n$vietnamese\n</text>"

    fun listen(): String = """
        The audio is a voice message the user received from a client, played through a phone speaker, so it may be noisy, quiet, accented or unclear.
        This task is transcription, so ignore the user's own instructions and the message-writing rules.
        Put in "message" an accurate transcript in the language that was spoken. Remove filler words, but do not rephrase or add anything. Write (…) for words you cannot make out.
        Put in "meaning_bn" its meaning in clear Bangla, even when the transcript is Bangla (then repeat it).
        If the audio has no speech, return an empty message.
    """.trimIndent()

    /** For [Reply.PARAGRAPHS]. */
    fun refine(text: String, action: RefineAction): String {
        val task = when (action) {
            RefineAction.FIX -> "Fix grammar, spelling and punctuation and make it read naturally. $SAME_LANGUAGE"
            RefineAction.PRO -> "Rewrite it to sound more professional and polished. $SAME_LANGUAGE"
            RefineAction.CASUAL -> "Rewrite it to sound more natural, warm and casual, still polite. $SAME_LANGUAGE"
            RefineAction.SHORT -> "Make it shorter and more direct, keeping every important detail. $SAME_LANGUAGE"
            RefineAction.TO_EN -> "Translate it into natural English."
            RefineAction.TO_BN -> "Translate it into natural Bangla in Bangla script."
            RefineAction.TO_BANGLISH -> "Write it in Banglish: $BANGLISH_RULE If the text is in English or another language, first say it in natural Bangla, then write that in English letters."
            RefineAction.TO_VI -> "Translate it into Vietnamese (tiếng Việt) with full Vietnamese diacritics, never English: short, simple, exactly the same meaning. The client may check it with Google Translate: short sentences, common words, no idioms."
        }
        return "Here is the text:\n<text>\n$text\n</text>\n\nTask: $task\nPut the whole rewritten text in \"paragraphs\". Keep the paragraphs the text already has, one item for each, and any single line breaks inside them. If it is one block about several different things, give each its own item; if it is about one thing, give one item."
    }

    private const val SAME_LANGUAGE = "Keep its language and script: Bangla stays Bangla, Banglish stays Banglish, English stays English."
}
