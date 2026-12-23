package com.barta.keyboard.language

/**
 * Bangla typed with English letters: "ami" → আমি, "bangladesh" → বাংলাদেশ. The same spelling rules
 * people know from Avro and other phonetic keyboards, written for Barta; checked against another
 * phonetic keyboard on the same phone (see `BanglaPhoneticTest`).
 *
 * Capitals count: t ত / T ট, d দ / D ড, n ন / N ণ, r র / R ড়, i ই / I ঈ, u উ / U ঊ, o (inherent
 * vowel) / O ও, S শ / s স, Sh ষ, Z ্য, y য় / after a consonant ্য. "rr" before a consonant is reph,
 * "rri" is ঋ.
 *
 * The whole word is worked out again on every key, so "s" (স) becomes শ when "h" follows.
 */
object BanglaPhonetic {

    /** What the text ends with, which decides the form of the next vowel or consonant. */
    private enum class End { START, CONSONANT, VOWEL, MARK }

    /** Letters by their English spelling; longer spellings win. */
    private val CONSONANTS: Map<String, String> = mapOf(
        "kkh" to "ক্ষ", "kSh" to "ক্ষ", "kh" to "খ", "k" to "ক", "q" to "ক",
        "gh" to "ঘ", "gg" to "জ্ঞ", "GG" to "জ্ঞ", "g" to "গ", "G" to "গ", "Ng" to "ঙ",
        "ch" to "ছ", "c" to "চ", "C" to "চ", "jNG" to "জ্ঞ", "jh" to "ঝ", "j" to "জ", "J" to "জ", "NG" to "ঞ",
        "Th" to "ঠ", "T" to "ট", "Dh" to "ঢ", "D" to "ড", "N" to "ণ",
        "th" to "থ", "t" to "ত", "dh" to "ধ", "d" to "দ", "n" to "ন",
        "ph" to "ফ", "f" to "ফ", "p" to "প", "bh" to "ভ", "v" to "ভ", "b" to "ব", "m" to "ম",
        "z" to "য", "r" to "র", "l" to "ল",
        "Sh" to "ষ", "sh" to "শ", "S" to "শ", "s" to "স", "h" to "হ",
        "Rh" to "ঢ়", "R" to "ড়",
    )

    private const val HASANTA = '্'

    /** Pairs that join when typed without a vowel between them. Others stay side by side ("bolte" বলতে). */
    private val JOINS: Set<String> = (
        "কক কট কত কম কল কস কষ গধ গন গণ গম গল ঘন ঙক ঙখ ঙগ ঙঘ ঙম " +
            "চচ চছ চঞ জজ জঝ জঞ ঞচ ঞছ ঞজ ঞঝ টট ডড ণট ণঠ ণড ণঢ ণণ ণন ণম " +
            "তত তথ তন তম থম দগ দঘ দদ দধ দভ দম নট নঠ নড নত নথ নদ নধ নন নম নস " +
            "পট পত পন পপ পল পস ফল বজ বদ বধ বব বল ভল মন মফ মভ মপ মব মম মল " +
            "লক লগ লট লড লপ লম লল লফ শচ শছ শন শম শল ষক ষট ষঠ ষণ ষপ ষফ ষম " +
            "সক সখ সট সত সথ সন সপ সফ সম সল হন হণ হম হল"
        ).split(' ').toSet()

    /** Common words whose usual English spelling gives something else by the rules. [SUFFIXES] may follow. */
    private val WORDS: Map<String, String> = mapOf(
        "amra" to "আমরা", "tomra" to "তোমরা", "apni" to "আপনি", "apnar" to "আপনার", "apnake" to "আপনাকে",
        "apnara" to "আপনারা", "jonno" to "জন্য", "jodi" to "যদি", "dukkho" to "দুঃখ", "dhaka" to "ঢাকা",
        "hridoy" to "হৃদয়", "bidyut" to "বিদ্যুৎ", "ujjol" to "উজ্জ্বল", "chittagong" to "চট্টগ্রাম",
        "eid" to "ঈদ", "school" to "স্কুল", "college" to "কলেজ", "university" to "ইউনিভার্সিটি",
        "phone" to "ফোন", "mobile" to "মোবাইল", "facebook" to "ফেসবুক", "messenger" to "মেসেঞ্জার",
        "whatsapp" to "হোয়াটসঅ্যাপ", "youtube" to "ইউটিউব", "google" to "গুগল", "internet" to "ইন্টারনেট",
        "computer" to "কম্পিউটার", "laptop" to "ল্যাপটপ", "office" to "অফিস", "doctor" to "ডাক্তার",
        "hospital" to "হাসপাতাল", "bus" to "বাস", "train" to "ট্রেন", "bike" to "বাইক", "ticket" to "টিকেট",
        "bank" to "ব্যাংক", "video" to "ভিডিও", "photo" to "ফটো", "picture" to "পিকচার", "camera" to "ক্যামেরা",
        "gallery" to "গ্যালারি", "class" to "ক্লাস", "sir" to "স্যার", "madam" to "ম্যাডাম", "ok" to "ওকে",
        "okay" to "ওকে", "sorry" to "সরি", "please" to "প্লিজ", "thanks" to "থ্যাংকস", "welcome" to "ওয়েলকাম",
        "hello" to "হ্যালো", "good" to "গুড", "nice" to "নাইস", "best" to "বেস্ট", "cool" to "কুল",
        "super" to "সুপার", "great" to "গ্রেট", "fine" to "ফাইন", "busy" to "বিজি", "free" to "ফ্রি",
        "ready" to "রেডি", "wait" to "ওয়েট", "perfect" to "পারফেক্ট", "code" to "কোড", "coding" to "কোডিং",
        "font" to "ফন্ট", "update" to "আপডেট", "message" to "মেসেজ", "copy" to "কপি", "paste" to "পেস্ট",
        "file" to "ফাইল", "link" to "লিঙ্ক", "app" to "অ্যাপ", "apps" to "অ্যাপস", "system" to "সিস্টেম",
        "page" to "পেজ", "group" to "গ্রুপ", "post" to "পোস্ট", "comment" to "কমেন্ট", "share" to "শেয়ার",
        "like" to "লাইক", "fix" to "ফিক্স", "setting" to "সেটিং", "settings" to "সেটিংস",
        "keyboard" to "কিবোর্ড", "gboard" to "জিবোর্ড", "nexboard" to "নেক্সবোর্ড", "gemini" to "জেমিনি",
        "screen" to "স্ক্রিন", "screenshot" to "স্ক্রিনশট", "voice" to "ভয়েস", "call" to "কল",
        "chat" to "চ্যাট", "number" to "নাম্বার", "time" to "টাইম", "date" to "ডেট", "online" to "অনলাইন",
        "offline" to "অফলাইন", "account" to "অ্যাকাউন্ট", "profile" to "প্রোফাইল", "password" to "পাসওয়ার্ড",
        "email" to "ইমেইল", "browser" to "ব্রাউজার", "chrome" to "ক্রোম", "android" to "অ্যান্ড্রয়েড",
        "iphone" to "আইফোন", "samsung" to "স্যামসাং", "vivo" to "ভিভো", "download" to "ডাউনলোড",
        "upload" to "আপলোড", "install" to "ইনস্টল", "uninstall" to "আনইনস্টল", "login" to "লগইন",
        "logout" to "লগআউট", "cancel" to "ক্যান্সেল", "delete" to "ডিলিট", "save" to "সেভ", "send" to "সেন্ড",
        "open" to "ওপেন", "close" to "ক্লোজ", "start" to "স্টার্ট", "stop" to "স্টপ", "check" to "চেক",
        "click" to "ক্লিক", "button" to "বাটন", "theme" to "থিম", "style" to "স্টাইল", "size" to "সাইজ",
        "type" to "টাইপ", "line" to "লাইন", "site" to "সাইট", "note" to "নোট", "home" to "হোম",
        "game" to "গেম", "live" to "লাইভ", "price" to "প্রাইস", "order" to "অর্ডার", "payment" to "পেমেন্ট",
        "client" to "ক্লায়েন্ট", "business" to "বিজনেস", "company" to "কোম্পানি", "service" to "সার্ভিস",
        "support" to "সাপোর্ট", "problem" to "প্রবলেম", "solution" to "সলিউশন", "option" to "অপশন",
        "version" to "ভার্সন", "server" to "সার্ভার", "network" to "নেটওয়ার্ক", "wifi" to "ওয়াইফাই",
        "data" to "ডাটা", "battery" to "ব্যাটারি", "charger" to "চার্জার", "music" to "মিউজিক",
        "movie" to "মুভি", "status" to "স্ট্যাটাস", "story" to "স্টোরি", "channel" to "চ্যানেল",
        "contact" to "কন্টাক্ট", "custom" to "কাস্টম", "design" to "ডিজাইন", "error" to "এরর",
        "result" to "রেজাল্ট", "friend" to "ফ্রেন্ড", "family" to "ফ্যামিলি", "location" to "লোকেশন",
        "address" to "অ্যাড্রেস", "delivery" to "ডেলিভারি", "bkash" to "বিকাশ", "rocket" to "রকেট",
        "icon" to "আইকন", "color" to "কালার", "list" to "লিস্ট", "menu" to "মেনু", "search" to "সার্চ",
        "backup" to "ব্যাকআপ", "restore" to "রিস্টোর", "sync" to "সিঙ্ক", "reset" to "রিসেট",
        "restart" to "রিস্টার্ট", "power" to "পাওয়ার", "volume" to "ভলিউম", "sound" to "সাউন্ড",
        "audio" to "অডিও", "record" to "রেকর্ড", "text" to "টেক্সট", "word" to "ওয়ার্ড", "emoji" to "ইমোজি",
        "sticker" to "স্টিকার", "pdf" to "পিডিএফ", "apk" to "এপিকে", "build" to "বিল্ড",
        "release" to "রিলিজ", "github" to "গিটহাব", "commit" to "কমিট", "push" to "পুশ",
        "script" to "স্ক্রিপ্ট", "prompt" to "প্রম্পট", "model" to "মডেল", "token" to "টোকেন",
        "admin" to "অ্যাডমিন", "user" to "ইউজার", "member" to "মেম্বার", "owner" to "ওনার",
        "review" to "রিভিউ", "report" to "রিপোর্ট", "block" to "ব্লক", "verify" to "ভেরিফাই",
        "recover" to "রিকভার", "recovery" to "রিকভারি", "suspend" to "সাসপেন্ড", "disable" to "ডিসেবল",
        "active" to "অ্যাক্টিভ", "boost" to "বুস্ট", "follow" to "ফলো", "follower" to "ফলোয়ার",
        "subscribe" to "সাবস্ক্রাইব", "watch" to "ওয়াচ", "play" to "প্লে", "pause" to "পজ",
        "next" to "নেক্সট", "back" to "ব্যাক", "skip" to "স্কিপ", "confirm" to "কনফার্ম",
        "connect" to "কানেক্ট", "control" to "কন্ট্রোল", "complete" to "কমপ্লিট", "create" to "ক্রিয়েট",
        "edit" to "এডিট", "remove" to "রিমুভ", "clear" to "ক্লিয়ার", "select" to "সিলেক্ট",
        "direct" to "ডাইরেক্ট", "local" to "লোকাল", "public" to "পাবলিক", "private" to "প্রাইভেট",
        "special" to "স্পেশাল", "original" to "অরিজিনাল", "default" to "ডিফল্ট", "normal" to "নরমাল",
        "simple" to "সিম্পল", "basic" to "বেসিক", "premium" to "প্রিমিয়াম", "total" to "টোটাল",
        "final" to "ফাইনাল", "extra" to "এক্সট্রা", "double" to "ডাবল", "single" to "সিঙ্গেল",
        "center" to "সেন্টার", "middle" to "মিডল", "full" to "ফুল", "short" to "শর্ট",
        "smart" to "স্মার্ট", "auto" to "অটো", "manual" to "ম্যানুয়াল",
        "avro" to "অভ্র", "avroo" to "অভ্র", "abro" to "অভ্র", "obro" to "অভ্র",
        "jibord" to "জিবোর্ড", "kibord" to "কিবোর্ড", "bepar" to "ব্যাপার", "bebohar" to "ব্যবহার",
        "babsa" to "ব্যবসা", "byabosa" to "ব্যবসা", "bekti" to "ব্যক্তি", "besto" to "ব্যস্ত",
        "beasto" to "ব্যস্ত", "korse" to "করছে", "korsi" to "করছি", "bolse" to "বলছে",
        "bolsi" to "বলছি", "dise" to "দিছে", "disi" to "দিছি", "nise" to "নিছে",
        "nisi" to "নিছি", "hoise" to "হইছে", "hoisi" to "হইছি", "kortesi" to "করতেছি",
        "kortese" to "করতেছে", "boltesi" to "বলতেছি", "boltese" to "বলতেছে", "dekhtesi" to "দেখতেছি",
        "dekhtese" to "দেখতেছে", "jasse" to "যাচ্ছে", "asse" to "আসছে", "kibabe" to "কিভাবে",
        "kivave" to "কিভাবে", "jibon" to "জীবন", "karon" to "কারণ", "tarpor" to "তারপর",
        "erpor" to "এরপর", "tobuo" to "তবুও", "jehetu" to "যেহেতু", "jemon" to "যেমন",
        "temon" to "তেমন", "ekhane" to "এখানে", "okhane" to "ওখানে", "sekhane" to "সেখানে",
        "shekhane" to "সেখানে", "jekhane" to "যেখানে", "othoba" to "অথবা", "tobe" to "তবে",
        "ebar" to "এবার", "shobar" to "সবার", "sobar" to "সবার", "shobkichu" to "সবকিছু",
        "sobkichu" to "সবকিছু", "kichui" to "কিছুই", "konodin" to "কোনোদিন", "ekdom" to "একদম",
        "ekhonoi" to "এখনই", "ekhoni" to "এখনই", "korechi" to "করেছি", "koreche" to "করেছে",
        "koreni" to "করেনি", "boleni" to "বলেনি", "dekhini" to "দেখিনি", "dekhlam" to "দেখলাম",
        "sunlam" to "শুনলাম", "shunlam" to "শুনলাম", "bollam" to "বললাম", "nilam" to "নিলাম",
        "dilam" to "দিলাম", "khelam" to "খেলাম", "aslam" to "আসলাম", "ashlam" to "আসলাম",
        "thaklam" to "থাকলাম", "asbe" to "আসবে", "ashbe" to "আসবে", "jabe" to "যাবে",
        "parbe" to "পারবে", "sothik" to "সঠিক", "shothik" to "সঠিক", "ultapalta" to "উল্টাপাল্টা",
        "shomossa" to "সমস্যা", "bishwobiddaloy" to "বিশ্ববিদ্যালয়", "poriborton" to "পরিবর্তন", "kokhono" to "কখনো",
        "kichukkhon" to "কিছুক্ষণ", "opeksha" to "অপেক্ষা", "opekkha" to "অপেক্ষা", "shuru" to "শুরু",
        "suru" to "শুরু", "bujhina" to "বুঝিনা", "ashole" to "আসলে", "asole" to "আসলে",
        "koyta" to "কয়টা", "koyekta" to "কয়েকটা", "koyek" to "কয়েক", "shokol" to "সকল",
        "sokol" to "সকল", "onekei" to "অনেকেই", "ektuo" to "একটুও", "tinta" to "তিনটা",
        "besi" to "বেশি", "porshu" to "পরশু", "sondha" to "সন্ধ্যা", "shondha" to "সন্ধ্যা",
        "ratre" to "রাত্রে", "ranna" to "রান্না", "poisha" to "পয়সা", "poisa" to "পয়সা",
        "kototuku" to "কতটুকু", "jototuku" to "যতটুকু", "dost" to "দোস্ত", "instagram" to "ইনস্টাগ্রাম",
        "telegram" to "টেলিগ্রাম", "tiktok" to "টিকটক", "software" to "সফটওয়্যার", "hardware" to "হার্ডওয়্যার",
        "website" to "ওয়েবসাইট", "domain" to "ডোমেইন", "hosting" to "হোস্টিং", "graphic" to "গ্রাফিক",
        "graphics" to "গ্রাফিক্স", "editor" to "এডিটর", "export" to "এক্সপোর্ট", "import" to "ইমপোর্ট",
        "format" to "ফরম্যাট", "folder" to "ফোল্ডার", "filter" to "ফিল্টার", "effect" to "ইফেক্ট",
        "render" to "রেন্ডার", "pixel" to "পিক্সেল", "frame" to "ফ্রেম", "layer" to "লেয়ার",
        "banner" to "ব্যানার", "poster" to "পোস্টার", "cover" to "কভার", "reaction" to "রিয়েকশন",
        "mention" to "মেনশন", "caption" to "ক্যাপশন", "hashtag" to "হ্যাশট্যাগ", "reply" to "রিপ্লাই",
        "forward" to "ফরওয়ার্ড", "archive" to "আর্কাইভ", "refresh" to "রিফ্রেশ", "reload" to "রিলোড",
        "submit" to "সাবমিট", "register" to "রেজিস্টার", "signup" to "সাইনআপ", "signin" to "সাইনইন",
        "verified" to "ভেরিফায়েড", "pending" to "পেন্ডিং", "approve" to "অ্যাপ্রুভ", "approved" to "অ্যাপ্রুভড",
        "reject" to "রিজেক্ট", "rejected" to "রিজেক্টেড", "appeal" to "আপিল", "policy" to "পলিসি",
        "privacy" to "প্রাইভেসি", "security" to "সিকিউরিটি", "notification" to "নোটিফিকেশন", "permission" to "পারমিশন",
        "storage" to "স্টোরেজ", "memory" to "মেমোরি", "cache" to "ক্যাশ", "signal" to "সিগন্যাল",
        "router" to "রাউটার", "hotspot" to "হটস্পট", "bluetooth" to "ব্লুটুথ", "charging" to "চার্জিং",
        "display" to "ডিসপ্লে", "brightness" to "ব্রাইটনেস", "speaker" to "স্পিকার", "headphone" to "হেডফোন",
        "earphone" to "ইয়ারফোন", "microphone" to "মাইক্রোফোন", "scanner" to "স্ক্যানার", "printer" to "প্রিন্টার",
        "adapter" to "অ্যাডাপ্টার", "cable" to "কেবল", "market" to "মার্কেট", "brand" to "ব্র্যান্ড",
        "product" to "প্রোডাক্ট", "parcel" to "পার্সেল", "courier" to "কুরিয়ার", "district" to "ডিস্ট্রিক্ট",
        "routine" to "রুটিন", "subject" to "সাবজেক্ট", "chapter" to "চ্যাপ্টার", "lesson" to "লেসন",
        "teacher" to "টিচার", "student" to "স্টুডেন্ট", "partner" to "পার্টনার", "customer" to "কাস্টমার",
        "project" to "প্রোজেক্ট", "budget" to "বাজেট", "charge" to "চার্জ", "bonus" to "বোনাস",
        "offer" to "অফার", "discount" to "ডিসকাউন্ট", "salary" to "স্যালারি", "income" to "ইনকাম",
        "profit" to "প্রফিট", "wallet" to "ওয়ালেট", "nagad" to "নগদ", "upay" to "উপায়",
        "invoice" to "ইনভয়েস", "receipt" to "রিসিট", "balance" to "ব্যালেন্স", "target" to "টার্গেট",
        "plan" to "প্ল্যান", "team" to "টিম", "meeting" to "মিটিং", "branch" to "ব্রাঞ্চ",
        "manager" to "ম্যানেজার", "director" to "ডিরেক্টর", "patient" to "পেশেন্ট", "medicine" to "মেডিসিন",
        "tablet" to "ট্যাবলেট", "clinic" to "ক্লিনিক", "urgent" to "আর্জেন্ট", "important" to "ইম্পর্ট্যান্ট",
        "serious" to "সিরিয়াস", "sure" to "সিওর", "exact" to "এক্সাক্ট", "actual" to "অ্যাকচুয়াল",
        "first" to "ফার্স্ট", "second" to "সেকেন্ড", "third" to "থার্ড", "right" to "রাইট",
        "left" to "লেফট", "view" to "ভিউ", "show" to "শো", "hide" to "হাইড",
        "resume" to "রিজিউম", "reel" to "রিল", "reels" to "রিলস", "image" to "ইমেজ",
        "song" to "সং", "mail" to "মেইল", "gmail" to "জিমেইল", "drive" to "ড্রাইভ",
        "sheet" to "শিট", "sheets" to "শিটস", "slide" to "স্লাইড", "slides" to "স্লাইডস",
        "docs" to "ডকস", "excel" to "এক্সেল", "powerpoint" to "পাওয়ারপয়েন্ট", "firefox" to "ফায়ারফক্স",
        "brave" to "ব্রেভ", "opera" to "অপেরা", "windows" to "উইন্ডোজ", "linux" to "লিনাক্স",
        "termux" to "টার্মাক্স", "python" to "পাইথন", "kotlin" to "কটলিন", "java" to "জাভা",
        "merge" to "মার্জ", "debug" to "ডিবাগ", "issue" to "ইস্যু", "bug" to "বাগ",
        "patch" to "প্যাচ", "beta" to "বিটা", "alpha" to "আলফা", "ultra" to "আল্ট্রা",
        "mini" to "মিনি", "lite" to "লাইট", "dark" to "ডার্ক", "light" to "লাইট",
        "mode" to "মোড", "speed" to "স্পিড", "fast" to "ফাস্ট", "slow" to "স্লো",
        "medium" to "মিডিয়াম", "half" to "হাফ", "empty" to "এম্পটি", "cricket" to "ক্রিকেট",
        "football" to "ফুটবল", "badminton" to "ব্যাডমিন্টন", "match" to "ম্যাচ", "goal" to "গোল",
        "player" to "প্লেয়ার", "coach" to "কোচ", "captain" to "ক্যাপ্টেন", "league" to "লিগ",
        "world" to "ওয়ার্ল্ড", "coffee" to "কফি", "juice" to "জুস", "cake" to "কেক",
        "burger" to "বার্গার", "pizza" to "পিৎজা", "pasta" to "পাস্তা", "noodles" to "নুডুলস",
        "biryani" to "বিরিয়ানি", "biriyani" to "বিরিয়ানি", "salad" to "সালাদ", "soup" to "সুপ",
        "mango" to "ম্যাঙ্গো", "banana" to "ব্যানানা", "apple" to "অ্যাপল", "orange" to "অরেঞ্জ",
        "hotel" to "হোটেল", "restaurant" to "রেস্টুরেন্ট", "airport" to "এয়ারপোর্ট", "station" to "স্টেশন",
        "driver" to "ড্রাইভার", "rider" to "রাইডার", "passenger" to "প্যাসেঞ্জার", "travel" to "ট্রাভেল",
        "guide" to "গাইড", "route" to "রুট", "zone" to "জোন", "area" to "এরিয়া",
        "place" to "প্লেস", "point" to "পয়েন্ট", "spot" to "স্পট",
        "achha" to "আচ্ছা", "accha" to "আচ্ছা", "assa" to "আচ্ছা", "acha" to "আচ্ছা",
        "hmm" to "হুম", "hmmm" to "হুম", "hum" to "হুম", "oho" to "ওহো",
        "are" to "আরে", "dhur" to "ধুর", "bapre" to "বাপরে", "alhamdulillah" to "আলহামদুলিল্লাহ",
        "mashallah" to "মাশাল্লাহ", "inshallah" to "ইনশাল্লাহ", "subhanallah" to "সুবহানাল্লাহ", "astaghfirullah" to "আস্তাগফিরুল্লাহ",
        "assalamualaikum" to "আসসালামু আলাইকুম", "walaikumussalam" to "ওয়ালাইকুমুস সালাম", "allahhafez" to "আল্লাহ হাফেজ", "khuda" to "খোদা",
        "khodahafez" to "খোদা হাফেজ", "shuvokamona" to "শুভকামনা", "shuvoratri" to "শুভরাত্রি", "shuvosokal" to "শুভসকাল",
        "ovinandhon" to "অভিনন্দন", "obhinondon" to "অভিনন্দন", "mobarak" to "মোবারক", "jumma" to "জুম্মা",
        "jummah" to "জুম্মা", "namaz" to "নামাজ", "roza" to "রোজা", "seheri" to "সেহরি",
        "sehri" to "সেহরি", "iftar" to "ইফতার", "ramadan" to "রমজান", "romjan" to "রমজান",
        "kurbani" to "কুরবানি", "doaa" to "দোয়া", "doya" to "দোয়া", "amon" to "এমন",
        "amni" to "এমনি", "emni" to "এমনি", "temni" to "তেমনি", "jemni" to "যেমনি",
        "ekhono" to "এখনো", "tokhono" to "তখনো", "jokhono" to "যখনো", "kothao" to "কোথাও",
        "ekhaneo" to "এখানেও", "okhaneo" to "ওখানেও", "sekhaneo" to "সেখানেও", "kisu" to "কিছু",
        "kisui" to "কিছুই", "kisukkhon" to "কিছুক্ষণ", "onekta" to "অনেকটা", "onnek" to "অনেক",
        "kom" to "কম", "komi" to "কমই", "besh" to "বেশ", "beshi" to "বেশি",
        "khuboi" to "খুবই", "osadharon" to "অসাধারণ", "darun" to "দারুণ", "osthir" to "অস্থির",
        "joss" to "জোস", "baje" to "বাজে", "faltu" to "ফালতু", "bekar" to "বেকার",
        "shohoj" to "সহজ", "sohoj" to "সহজ", "kothin" to "কঠিন", "bhalo" to "ভালো",
        "valoi" to "ভালোই", "bhaloi" to "ভালোই", "bhalobasha" to "ভালোবাসা", "adob" to "আদব",
        "ijjot" to "ইজ্জত", "soman" to "সমান", "shoman" to "সমান", "alga" to "আলগা",
        "alada" to "আলাদা", "ekshathe" to "একসাথে", "eksathe" to "একসাথে", "majhe" to "মাঝে",
        "majhkhane" to "মাঝখানে", "bahire" to "বাহিরে", "bhitore" to "ভিতরে", "vitore" to "ভিতরে",
        "nichen" to "নিচে", "upor" to "উপর", "pichone" to "পিছনে", "shamne" to "সামনে",
        "samne" to "সামনে", "pashe" to "পাশে", "kachhe" to "কাছে", "kache" to "কাছে",
        "dure" to "দূরে", "door" to "দূর", "taratari" to "তাড়াতাড়ি", "aste" to "আস্তে",
        "dhire" to "ধীরে", "chupchap" to "চুপচাপ", "hothat" to "হঠাৎ", "protibar" to "প্রতিবার",
        "protidin" to "প্রতিদিন", "saptaho" to "সপ্তাহ", "mash" to "মাস", "bochor" to "বছর",
        "bochhor" to "বছর", "tarikh" to "তারিখ", "shomoy" to "সময়", "shohore" to "শহরে",
        "sohor" to "শহর", "gram" to "গ্রাম", "deshe" to "দেশে", "bidesh" to "বিদেশ",
        "bideshe" to "বিদেশে", "dokan" to "দোকান", "bajar" to "বাজার", "gorib" to "গরিব",
        "dhoni" to "ধনী", "sobai" to "সবাই", "shobai" to "সবাই", "keu" to "কেউ",
        "keui" to "কেউই", "kauke" to "কাউকে", "shokole" to "সকলে", "manusher" to "মানুষের",
        "cheler" to "ছেলের", "meyer" to "মেয়ের", "boner" to "বোনের", "bhaier" to "ভাইয়ের",
        "vaier" to "ভাইয়ের", "babar" to "বাবার", "mayer" to "মায়ের", "bondhuder" to "বন্ধুদের",
        "amader" to "আমাদের", "tomader" to "তোমাদের", "tader" to "তাদের", "oder" to "ওদের",
        "amake" to "আমাকে", "tomake" to "তোমাকে", "take" to "তাকে", "oke" to "ওকে",
        "kake" to "কাকে", "jara" to "যারা", "tara" to "তারা", "je" to "যে",
        "shei" to "সেই", "sei" to "সেই", "ei" to "এই", "kon" to "কোন",
        "konta" to "কোনটা", "jenta" to "যেটা", "jeta" to "যেটা", "seta" to "সেটা",
        "sheta" to "সেটা", "eita" to "এইটা", "oita" to "ওইটা", "eigulo" to "এইগুলো",
        "oigulo" to "ওইগুলো", "segulo" to "সেগুলো", "shegulo" to "সেগুলো", "jegulo" to "যেগুলো",
        "kono" to "কোনো", "konota" to "কোনোটা", "ekek" to "একেক", "protita" to "প্রতিটা",
        "protek" to "প্রত্যেক", "niye" to "নিয়ে", "diye" to "দিয়ে", "giye" to "গিয়ে",
        "kheye" to "খেয়ে", "peye" to "পেয়ে", "hoye" to "হয়ে", "kore" to "করে",
        "bole" to "বলে", "dekhe" to "দেখে", "shune" to "শুনে", "sune" to "শুনে",
        "rekhe" to "রেখে", "ene" to "এনে", "phele" to "ফেলে", "fele" to "ফেলে",
        "chole" to "চলে", "uthe" to "উঠে", "bose" to "বসে", "boshe" to "বসে",
        "ese" to "এসে", "eshe" to "এসে", "porbe" to "পড়বে", "porche" to "পড়ছে",
        "porchi" to "পড়ছি", "porlam" to "পড়লাম", "porashona" to "পড়াশোনা", "porasuna" to "পড়াশোনা",
        "likhchi" to "লিখছি", "likhche" to "লিখছে", "likhbo" to "লিখবো", "likhe" to "লিখে",
        "likhlam" to "লিখলাম", "likhte" to "লিখতে", "korte" to "করতে", "kortam" to "করতাম",
        "korben" to "করবেন", "koren" to "করেন", "korish" to "করিস", "bolte" to "বলতে",
        "boltam" to "বলতাম", "bolbo" to "বলবো", "bolben" to "বলবেন", "bolen" to "বলেন",
        "bolish" to "বলিস", "dekhbo" to "দেখবো", "dekhben" to "দেখবেন", "dekhen" to "দেখেন",
        "dekho" to "দেখো", "shunbo" to "শুনবো", "shunben" to "শুনবেন", "shunen" to "শুনেন",
        "shuno" to "শুনো", "suno" to "শুনো", "jaben" to "যাবেন", "jan" to "যান",
        "ashbo" to "আসবো", "asbo" to "আসবো", "ashen" to "আসেন", "asen" to "আসেন",
        "asho" to "আসো", "aso" to "আসো", "dibo" to "দিবো", "diben" to "দিবেন",
        "den" to "দেন", "nibo" to "নিবো", "niben" to "নিবেন", "nen" to "নেন",
        "nao" to "নাও", "khabo" to "খাবো", "khaben" to "খাবেন", "khan" to "খান",
        "khao" to "খাও", "ghumabo" to "ঘুমাবো", "ghuma" to "ঘুমা", "ghum" to "ঘুম",
        "pathabo" to "পাঠাবো", "pathao" to "পাঠাও", "pathan" to "পাঠান", "pathai" to "পাঠাই",
        "pathalam" to "পাঠালাম", "pathachi" to "পাঠাচ্ছি", "pathacche" to "পাঠাচ্ছে", "pathiyeche" to "পাঠিয়েছে",
        "pathiye" to "পাঠিয়ে", "dhoro" to "ধরো", "dhore" to "ধরে", "dhorchi" to "ধরছি",
        "parbo" to "পারবো", "parben" to "পারবেন", "paren" to "পারেন", "parini" to "পারিনি",
        "lagche" to "লাগছে", "laglo" to "লাগলো", "lagto" to "লাগতো", "holo" to "হলো",
        "hobe" to "হবে", "hoto" to "হতো", "hoyto" to "হয়তো", "thakbo" to "থাকবো",
        "thakben" to "থাকবেন", "thaken" to "থাকেন", "thako" to "থাকো", "thak" to "থাক",
        "rakho" to "রাখো", "rakhen" to "রাখেন", "rakhbo" to "রাখবো", "rakha" to "রাখা",
        "chesta" to "চেষ্টা", "cheshta" to "চেষ্টা", "dorkari" to "দরকারি", "jokhoni" to "যখনই",
        "takhon" to "তখন", "jodio" to "যদিও", "tobu" to "তবু", "ar" to "আর",
        "aro" to "আরো", "shebar" to "সেবার", "chinta" to "চিন্তা", "bhoy" to "ভয়",
        "voy" to "ভয়", "kosto" to "কষ্ট", "koshto" to "কষ্ট", "shukh" to "সুখ",
        "sukh" to "সুখ", "mon" to "মন", "kotha" to "কথা", "golpo" to "গল্প",
        "khabar" to "খাবার", "pani" to "পানি", "jol" to "জল", "bhat" to "ভাত",
        "torkari" to "তরকারি", "mach" to "মাছ", "mangsho" to "মাংস", "dim" to "ডিম",
        "dudh" to "দুধ", "chini" to "চিনি", "lobon" to "লবণ", "tel" to "তেল",
        "cha" to "চা", "biri" to "বিড়ি", "hawa" to "হাওয়া", "bristi" to "বৃষ্টি",
        "brishti" to "বৃষ্টি", "rod" to "রোদ", "gorom" to "গরম", "thanda" to "ঠাণ্ডা",
        "shit" to "শীত", "chobi" to "ছবি", "gaan" to "গান", "natok" to "নাটক",
        "khela" to "খেলা", "math" to "মাঠ", "boi" to "বই", "khata" to "খাতা",
        "kolom" to "কলম", "chokh" to "চোখ", "mukh" to "মুখ", "haat" to "হাত",
        "matha" to "মাথা", "pet" to "পেট", "gor" to "গড়", "bhul" to "ভুল",
        "vul" to "ভুল", "sattyi" to "সত্যি", "gun" to "গুণ", "dam" to "দাম",
        "tk" to "টাকা", "taka" to "টাকা", "paisa" to "পয়সা", "hisab" to "হিসাব",
        "hishab" to "হিসাব", "labh" to "লাভ", "khoti" to "ক্ষতি", "losh" to "লস",
        "karbar" to "কারবার", "chakri" to "চাকরি", "chokri" to "চাকরি", "kaj" to "কাজ",
        "kaje" to "কাজে", "kajer" to "কাজের", "kama" to "কামা", "kamanor" to "কামানোর",
        "shesh" to "শেষ", "porda" to "পর্দা", "barta" to "বার্তা", "khobor" to "খবর",
        "somachar" to "সমাচার", "gontobbo" to "গন্তব্য", "upokar" to "উপকার", "subidha" to "সুবিধা",
        "oshubidha" to "অসুবিধা", "osubidha" to "অসুবিধা", "daitto" to "দায়িত্ব", "shikkha" to "শিক্ষা",
        "jiggasha" to "জিজ্ঞাসা", "proshno" to "প্রশ্ন", "uttor" to "উত্তর", "shomadhan" to "সমাধান",
        "somadhan" to "সমাধান", "bisoy" to "বিষয়", "bishoy" to "বিষয়", "karone" to "কারণে",
        "uddessho" to "উদ্দেশ্য", "porikkha" to "পরীক্ষা", "falafl" to "ফলাফল", "folafol" to "ফলাফল",
        "nirdeshona" to "নির্দেশনা", "onurodh" to "অনুরোধ", "onumoti" to "অনুমতি", "shoho" to "সহ",
        "soho" to "সহ", "chara" to "ছাড়া", "chhara" to "ছাড়া", "moddhe" to "মধ্যে",
        "kintu" to "কিন্তু", "ebong" to "এবং", "jothesto" to "যথেষ্ট", "jothestho" to "যথেষ্ট",
        "oboshsho" to "অবশ্য", "oboshshoi" to "অবশ্যই", "obossoi" to "অবশ্যই", "shombhob" to "সম্ভব",
        "sombhob" to "সম্ভব", "oshombhob" to "অসম্ভব", "osombhob" to "অসম্ভব", "shundor" to "সুন্দর",
        "sundor" to "সুন্দর", "proyojon" to "প্রয়োজন", "proyojonio" to "প্রয়োজনীয়", "goruttopurno" to "গুরুত্বপূর্ণ",
        "guruttopurno" to "গুরুত্বপূর্ণ", "sadharonto" to "সাধারণত", "vison" to "ভীষণ", "bhishon" to "ভীষণ",
        "bhison" to "ভীষণ", "sara" to "সারা", "shara" to "সারা", "selfie" to "সেলফি",
        "zoom" to "জুম", "flash" to "ফ্ল্যাশ", "missed" to "মিসড", "sim" to "সিম",
        "recharge" to "রিচার্জ", "mb" to "এমবি", "gb" to "জিবি", "bundle" to "বান্ডেল",
        "package" to "প্যাকেজ", "minute" to "মিনিট", "hour" to "আওয়ার", "alarm" to "অ্যালার্ম",
        "timer" to "টাইমার", "calendar" to "ক্যালেন্ডার", "album" to "অ্যালবাম", "wallpaper" to "ওয়ালপেপার",
        "ringtone" to "রিংটোন", "vibration" to "ভাইব্রেশন", "silent" to "সাইলেন্ট", "airplane" to "এয়ারপ্লেন",
        "map" to "ম্যাপ", "maps" to "ম্যাপস", "translate" to "ট্রান্সলেট", "translator" to "ট্রান্সলেটর",
        "dict" to "ডিকশনারি", "dictionary" to "ডিকশনারি", "calculator" to "ক্যালকুলেটর", "weather" to "ওয়েদার",
        "compass" to "কম্পাস", "flashlight" to "ফ্ল্যাশলাইট", "recorder" to "রেকর্ডার", "notes" to "নোটস",
        "reminder" to "রিমাইন্ডার", "task" to "টাস্ক", "tasks" to "টাস্কস", "keep" to "কিপ",
        "history" to "হিস্ট্রি", "bookmark" to "বুকমার্ক", "tab" to "ট্যাব", "tabs" to "ট্যাবস",
        "incognito" to "ইনকগনিটো", "vpn" to "ভিপিএন", "proxy" to "প্রক্সি", "ping" to "পিং",
        "lag" to "ল্যাগ", "crash" to "ক্র্যাশ", "hang" to "হ্যাং", "smooth" to "স্মুথ",
        "laggy" to "ল্যাগি", "upgrade" to "আপগ্রেড", "downgrade" to "ডাউনগ্রেড", "cut" to "কাট",
        "undo" to "আনডু", "redo" to "রিডু", "all" to "অল", "rename" to "রিনেম",
        "move" to "মুভ", "zip" to "জিপ", "extract" to "এক্সট্রাক্ট", "compress" to "কমপ্রেস",
        "scan" to "স্ক্যান", "print" to "প্রিন্ট", "signout" to "সাইনআউট", "username" to "ইউজারনেম",
        "otp" to "ওটিপি", "pin" to "পিন", "verification" to "ভেরিফিকেশন", "done" to "ডান",
        "finish" to "ফিনিশ", "success" to "সাকসেস", "successful" to "সাকসেসফুল", "failed" to "ফেইল্ড",
        "warning" to "ওয়ার্নিং", "info" to "ইনফো", "help" to "হেল্প", "about" to "অ্যাবাউট",
        "feedback" to "ফিডব্যাক", "rating" to "রেটিং", "star" to "স্টার", "unblock" to "আনব্লক",
        "mute" to "মিউট", "unmute" to "আনমিউট", "spam" to "স্প্যাম", "draft" to "ড্রাফট",
        "sent" to "সেন্ট", "inbox" to "ইনবক্স", "trash" to "ট্র্যাশ", "tag" to "ট্যাগ",
        "bio" to "বায়ো", "avatar" to "অ্যাভাটার", "community" to "কমিউনিটি", "moderator" to "মডারেটর",
        "following" to "ফলোয়িং", "subscriber" to "সাবস্ক্রাইবার", "viewer" to "ভিউয়ার", "creator" to "ক্রিয়েটর",
        "influencer" to "ইনফ্লুয়েন্সার", "stream" to "স্ট্রিম", "streaming" to "স্ট্রিমিং", "podcast" to "পডকাস্ট",
        "playlist" to "প্লেলিস্ট", "shorts" to "শর্টস", "thumbnail" to "থাম্বনেইল", "monetization" to "মনিটাইজেশন",
        "views" to "ভিউস", "reach" to "রিচ", "promotion" to "প্রমোশন", "sponsor" to "স্পন্সর",
        "buyer" to "বায়ার", "seller" to "সেলার", "shop" to "শপ", "store" to "স্টোর",
        "cart" to "কার্ট", "checkout" to "চেকআউট", "refund" to "রিফান্ড", "return" to "রিটার্ন",
        "tracking" to "ট্র্যাকিং", "voucher" to "ভাউচার", "coupon" to "কুপন", "cashback" to "ক্যাশব্যাক",
        "deal" to "ডিল", "sale" to "সেল", "rate" to "রেট", "bill" to "বিল",
        "commission" to "কমিশন", "expense" to "এক্সপেন্স", "card" to "কার্ড", "visa" to "ভিসা",
        "mastercard" to "মাস্টারকার্ড", "dollar" to "ডলার", "euro" to "ইউরো", "rupee" to "রুপি",
        "transfer" to "ট্রান্সফার", "deposit" to "ডিপোজিট", "withdraw" to "উইথড্র", "loan" to "লোন",
        "installment" to "কিস্তি", "tax" to "ট্যাক্স", "fee" to "ফি", "paid" to "পেইড",
        "trial" to "ট্রায়াল", "subscription" to "সাবস্ক্রিপশন", "monthly" to "মান্থলি", "yearly" to "ইয়ারলি",
        "daily" to "ডেইলি", "weekly" to "উইকলি", "twitter" to "টুইটার", "linkedin" to "লিংকডইন",
        "snapchat" to "স্ন্যাপচ্যাট", "pinterest" to "পিন্টারেস্ট", "reddit" to "রেডিট", "discord" to "ডিসকর্ড",
        "skype" to "স্কাইপ", "meet" to "মিট", "chatgpt" to "চ্যাটজিপিটি", "claude" to "ক্লড",
        "copilot" to "কোপাইলট", "canva" to "ক্যানভা", "capcut" to "ক্যাপকাট", "photoshop" to "ফটোশপ",
        "premiere" to "প্রিমিয়ার", "blender" to "ব্লেন্ডার", "figma" to "ফিগমা", "notion" to "নোশন",
        "spotify" to "স্পটিফাই", "netflix" to "নেটফ্লিক্স", "amazon" to "অ্যামাজন", "daraz" to "দারাজ",
        "uber" to "উবার", "foodpanda" to "ফুডপান্ডা", "shohoz" to "সহজ", "bdt" to "টাকা",
    )

    private val SUFFIXES = setOf("r", "e", "er", "te", "ta", "ti", "ke", "o", "i", "der", "gulo", "guli")

    /**
     * The Bangla for [typed]. Characters that are no English letters stay as they are.
     * [before]: the character already in the text right before it, so a vowel added to a finished
     * word takes the right form ("কর" + "e" → করে).
     */
    fun convert(typed: String, before: Char? = null): String {
        val start = endOf(before)
        return (if (start == End.START) word(typed) else null) ?: spell(typed, start)
    }

    private fun word(typed: String): String? {
        val lookup = if (typed.length >= 2 && typed[0].isUpperCase() && typed.drop(1).all { it.isLowerCase() }) {
            typed.lowercase()
        } else {
            typed
        }
        WORDS[lookup]?.let { return it }
        for (n in lookup.length - 1 downTo maxOf(3, lookup.length - 4)) {
            val stem = WORDS[lookup.substring(0, n)] ?: continue
            var suffix = lookup.substring(n)
            if (suffix !in SUFFIXES) continue
            // The e of "phone" / "code" is not heard: ফোন + ের, কোড + ে.
            val silent = lookup[n - 1] == 'e' && endOf(stem.last()) == End.CONSONANT
            if (silent && suffix == "r") suffix = "er"
            // "phonei", "jodio": ই and ও stand on their own there.
            if (suffix == "i") return stem + "ই"
            if (suffix == "o") return stem + "ও"
            return stem + spell(suffix, if (lookup[n - 1] in "aiou") End.VOWEL else endOf(stem.last()))
        }
        return null
    }

    /**
     * Alternate phonetic Bangla spellings for English loanwords typed in Avro (e.g. "c" -> ক/স,
     * silent trailing "e", trailing "y" -> ই, "tion" -> শন, "ge" -> জ), used by [SoundFix] and
     * [Suggester] to match dictionary words just like Gboard.
     */
    fun altBangla(letters: String): List<String> {
        val low = letters.lowercase()
        if (low.length < 2 || low.any { !isLetter(it) }) return emptyList()
        val forms = LinkedHashSet<String>()
        var f = low
            .replace("tion", "shon")
            .replace("sion", "shon")
            .replace("ck", "k")
        if (f.endsWith("ge") && f.length > 3) f = f.dropLast(2) + "j"
        if (f.endsWith("y") && f.length > 2) f = f.dropLast(1) + "i"
        // Replace 'c' (not 'ch') with 's' before e/i/y and 'k' elsewhere.
        val cFixed = buildString(f.length) {
            for (idx in f.indices) {
                val ch = f[idx]
                if (ch == 'c' && f.getOrNull(idx + 1) != 'h') {
                    val next = f.getOrNull(idx + 1)
                    append(if (next == 'e' || next == 'i' || next == 'y') 's' else 'k')
                } else {
                    append(ch)
                }
            }
        }
        if (cFixed != low) forms += cFixed
        // Silent trailing 'e' after a consonant (e.g. code -> kod, save -> sav, online -> onlin).
        if (cFixed.length >= 4 && cFixed.endsWith("e") && cFixed[cFixed.length - 2] !in "aeiou") {
            val noE = cFixed.dropLast(1)
            forms += noE
            // English magic-e vowel shifts: aCe -> eC (save -> sev), iCe -> aiC (file -> fail).
            if (noE.length >= 3) {
                val vIdx = noE.length - 2
                when (noE[vIdx]) {
                    'a' -> forms += noE.substring(0, vIdx) + "e" + noE.last()
                    'i' -> forms += noE.substring(0, vIdx) + "ai" + noE.last()
                }
            }
        }
        // 'y' between consonants sounds like 'i' (system -> sistem).
        val yFixed = cFixed.replace(Regex("(?<=[^aeiou])y(?=[^aeiou])"), "i")
        if (yFixed != cFixed && yFixed != low) forms += yFixed
        // Leading 'u' before consonant often sounds like 'a' in loanwords (update -> apdet).
        if (cFixed.startsWith("u") && cFixed.length >= 3 && cFixed[1] !in "aeiou") {
            forms += "a" + cFixed.substring(1)
            if (cFixed.length >= 4 && cFixed.endsWith("e") && cFixed[cFixed.length - 2] !in "aeiou") {
                val noE = "a" + cFixed.substring(1, cFixed.length - 1)
                forms += noE
                if (noE.length >= 3 && noE[noE.length - 2] == 'a') {
                    forms += noE.substring(0, noE.length - 2) + "e" + noE.last()
                }
            }
        }
        // Colloquial Bangla verb endings typed with 's' instead of 'ch': korse -> korche, kortesi -> kortechi.
        val verbFixes = listOf(
            "tesen" to "techen", "tesi" to "techi", "tese" to "teche",
            "silam" to "chilam", "silo" to "chilo", "sila" to "chila",
            "ssen" to "cchen", "sse" to "chhe", "se" to "che", "si" to "chi",
        )
        for ((from, to) in verbFixes) {
            if (low.length > from.length + 1 && low.endsWith(from)) {
                forms += low.dropLast(from.length) + to
                break
            }
        }
        // Leading 'a' sometimes represents 'o' (avro -> ovro).
        if (low.startsWith("a") && low.length >= 3 && low[1] !in "aeiou") {
            forms += "o" + low.substring(1)
        }
        // 'b' <-> 'v' for everyday chat spellings (kibabe -> kivabe, abro -> avro).
        if ('b' in low || 'v' in low) {
            forms += low.replace('b', 'v')
            forms += low.replace('v', 'b')
        }
        // 'be' at start often corresponds to 'ব্য' (bepar -> bZapar, bebohar -> bZobohar).
        if (low.startsWith("be") && low.length >= 4) {
            forms += "bZa" + low.substring(2)
            forms += "bZo" + low.substring(2)
        }
        // Collapse repeated consonants (somossa -> somosa).
        val collapsed = low.replace(Regex("([bcdfghjklmnpqrstvwxyz])\\1+"), "$1")
        if (collapsed != low) forms += collapsed
        return forms.map { spell(it, End.START) }.distinct()
    }

    private fun spell(typed: String, start: End): String {
        val out = StringBuilder()
        var end = start
        /** The last letter typed was a consonant with no vowel after it, so the next one may join it. */
        var open = false
        var i = 0
        fun at(k: Int) = typed.getOrNull(i + k)
        fun starts(s: String) = typed.startsWith(s, i)
        fun vowel(own: String, sign: String, length: Int, afterVowel: String = own) {
            out.append(if (open || end == End.CONSONANT) sign else if (end == End.VOWEL) afterVowel else own)
            end = End.VOWEL
            open = false
            i += length
        }
        fun consonant(letter: String, length: Int) {
            // "nj" ঞ্জ, "nc" ঞ্চ: before these letters ন is written ঞ.
            if (open && out.last() == 'ন' && letter[0] in "চছজঝ") out.setCharAt(out.lastIndex, 'ঞ')
            if (open && joins(out, letter)) out.append(HASANTA)
            out.append(letter)
            end = End.CONSONANT
            open = true
            i += length
        }
        while (i < typed.length) {
            val c = typed[i]
            when {
                starts("rri") -> vowel("ঋ", "ৃ", 3)
                // Reph: র্ on the consonant that follows.
                starts("rr") && at(2)?.let { it.isLetter() && it.lowercaseChar() !in "aeiou" && it != 'r' } == true -> {
                    out.append("র্")
                    end = End.START
                    open = false
                    i += 2
                }
                starts("OI") -> vowel("ঐ", "ৈ", 2)
                starts("OU") -> vowel("ঔ", "ৌ", 2)
                starts("oo") -> vowel("উ", "ু", 2)
                starts("ee") -> vowel("ঈ", "ী", 2)
                // "raat", "gaan": a long a, not two.
                starts("aa") -> vowel("আ", "া", 2, afterVowel = "য়া")
                c == 'a' || c == 'A' -> vowel("আ", "া", 1, afterVowel = "য়া")
                c == 'i' -> vowel("ই", "ি", 1)
                c == 'I' -> vowel("ঈ", "ী", 1)
                c == 'u' -> vowel("উ", "ু", 1)
                c == 'U' -> vowel("ঊ", "ূ", 1)
                c == 'e' || c == 'E' -> vowel("এ", "ে", 1)
                c == 'O' -> vowel("ও", "ো", 1)
                c == 'o' -> vowel("অ", "", 1, afterVowel = "ও")
                starts("ngg") -> consonant("ঙ্গ", 3)
                starts("ng") -> {
                    // ং, but with a vowel after it ঙ্গ: "song" সং, "songe" সঙ্গে.
                    if (at(2)?.let { it in "aeiouAEIOU" } == true) {
                        consonant("ঙ্গ", 2)
                    } else {
                        out.append("ং")
                        end = End.MARK
                        open = false
                        i += 2
                    }
                }
                // Written many ways in chats: "hochche", "hocchhe", "kichhu".
                starts("chchh") || starts("chch") -> {
                    consonant("চ", 0)
                    consonant("ছ", if (starts("chchh")) 5 else 4)
                }
                starts("chh") -> consonant("ছ", 3)
                (c == 'y' || c == 'Y' || c == 'Z') && open -> {
                    // র‍্য needs the joiner, else it would be reph on য.
                    out.append(if (out.endsWith("র") && !out.endsWith("্র")) "\u200D্য" else "্য")
                    i++
                }
                c == 'Z' -> consonant("য", 1)
                c == 'y' || c == 'Y' -> {
                    out.append(if (c == 'y' && end == End.START) "ইয়" else "য়")
                    end = End.CONSONANT
                    open = false
                    i++
                }
                c == 'w' || c == 'W' -> if (open) {
                    out.append("্ব")
                    i++
                } else {
                    out.append("ও")
                    end = End.VOWEL
                    i++
                }
                c == 'x' || c == 'X' -> {
                    if (end == End.START) out.append("এ")
                    consonant("ক্স", 1)
                }
                else -> {
                    val spelling = (3 downTo 1).firstNotNullOfOrNull { n -> spellingAt(typed, i, n) }
                    if (spelling != null) {
                        consonant(CONSONANTS.getValue(spelling.first), spelling.second)
                    } else {
                        out.append(c)
                        end = endOf(c)
                        open = false
                        i++
                    }
                }
            }
        }
        return out.toString()
    }

    /** The spelling of [n] letters at [i], and how many letters it takes. Capitals without a meaning of their own count as small. */
    private fun spellingAt(typed: String, i: Int, n: Int): Pair<String, Int>? {
        if (i + n > typed.length) return null
        val s = typed.substring(i, i + n)
        if (s in CONSONANTS) return s to n
        val low = s.map { if (it in "BCFHKLMPQVX") it.lowercaseChar() else it }.joinToString("")
        return if (low in CONSONANTS) low to n else null
    }

    /** Does [letter] join the consonant [out] ends with? */
    private fun joins(out: StringBuilder, letter: String): Boolean {
        val last = lastConsonant(out) ?: return false
        val first = letter[0]
        if (letter == "ড়" || letter == "ঢ়") return false
        // ্র goes under (nearly) every consonant.
        if (first == 'র') return last != 'র' && last != 'ঞ' && last != 'ণ' && last != 'ঙ'
        return "$last$first" in JOINS
    }

    private fun lastConsonant(out: StringBuilder): Char? = out.lastOrNull()?.takeIf { it in 'ক'..'হ' }

    private fun endOf(c: Char?): End = when (c) {
        null -> End.START
        in 'ক'..'হ', '\u09BC', 'ৎ' -> if (c == 'ৎ') End.MARK else End.CONSONANT
        in 'অ'..'ঔ', in 'া'..'ৌ' -> End.VOWEL
        'ং', 'ঃ', 'ঁ' -> End.MARK
        else -> End.START
    }

    fun isLetter(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z'

    /** Marks on long press that go into the word being typed as they are. */
    fun isMark(c: Char): Boolean = c == 'ঁ' || c == 'ঃ' || c == 'ৎ' || c == HASANTA
}
