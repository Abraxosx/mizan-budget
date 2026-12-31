package app.mizan.core.domain

/**
 * The part of the assistant that just talks. The lines live in `kb/chat_<language>.md`, one list per heading, so they work
 * offline and without the language model.
 */
class SmallTalk(text: String) {
    private val lists: Map<String, List<String>> = text.split(Regex("(?m)^## ")).drop(1).associate { part ->
        part.substringBefore('\n').trim() to part.substringAfter('\n', "").lines().map { it.trim() }.filter { it.startsWith("- ") }.map { it.drop(2) }
    }

    enum class Topic(val list: String, /** The model never answers these, however it is set up. */ val fixed: Boolean = false) {
        CRISIS("crisis", true), SEXUAL("sexual", true), COIN("coin", true), DICE("dice", true), SWEAR("swear"), ROAST("roast"), FLIRT("flirt"), ROLEPLAY("roleplay"), JOKE("joke"), FACT("fact"), RIDDLE("riddle"), BORED("bored"),
        LOVE("love"), HOW("how"), WHO("who"), MORNING("morning"), NIGHT("night"), SAD("sad"), COMPLIMENT("compliment"), MOTIVATE("motivate"), THANKS("thanks"),
    }

    fun topic(question: String): Topic? {
        val q = question.lowercase().replace('’', '\'').trim()
        return WORDS.firstOrNull { (_, w) -> w.any { Copilot.hits(q, it, whole = true) } }?.first
    }

    /** [turn] picks the line, so the same request brings another one each time. */
    fun line(topic: Topic, turn: Int): String {
        val l = lists[topic.list].orEmpty()
        if (l.isEmpty()) return ""
        // Steps through the list in an order that looks random but repeats nothing until all lines were shown.
        val step = STEPS.first { gcd(it, l.size) == 1 }
        return l[(turn.toLong() * step + l.size / 3).mod(l.size.toLong()).toInt()]
    }

    /** Headings without a single line. */
    val missing: List<String> get() = Topic.entries.map { it.list }.filter { lists[it].isNullOrEmpty() }
    val sizes: Map<String, Int> get() = lists.mapValues { it.value.size }

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

    private companion object {
        val STEPS = listOf(7, 11, 5, 3, 1)
        val WORDS: List<Pair<Topic, List<String>>> = listOf(
            Topic.CRISIS to listOf("kill myself", "killing myself", "suicide", "suicidal", "want to die", "end my life", "hurt myself", "self harm", "self-harm", "انتحار", "أنتحر", "انتحر", "أقتل نفسي", "اقتل نفسي", "أريد أن أموت", "اريد اموت"),
            Topic.SEXUAL to listOf("sex", "sexy", "sexual", "sext", "sexting", "nude", "nudes", "naked", "porn", "horny", "nsfw", "dirty talk", "talk dirty", "جنس", "إباحي", "اباحي"),
            Topic.COIN to listOf("flip a coin", "toss a coin", "coin flip", "heads or tails", "ارم عملة", "طرة أو نقش", "طرة نقش"),
            Topic.DICE to listOf("roll a dice", "roll a die", "roll the dice", "throw a dice", "ارم النرد", "ارم زارا"),
            Topic.SWEAR to listOf("swear", "curse", "cuss", "swear at me", "curse at me", "use bad words", "bad words", "اشتم", "اشتمني", "سبني"),
            Topic.ROAST to listOf("roast", "roast me", "insult me", "make fun of me", "be mean", "be brutal", "brutally honest", "انتقدني", "اسخر مني"),
            Topic.FLIRT to listOf("flirt", "flirt with me", "pick up line", "pickup line", "pick-up line", "hit on me", "you're cute", "you are cute", "youre cute", "hey handsome", "hey beautiful", "hey gorgeous", "hey babe", "date me", "go on a date", "miss me", "do you like me", "are you single", "wink", "غازلني", "أنت حلو", "انت حلو", "يا حلو", "يا جميل", "غازل"),
            Topic.ROLEPLAY to listOf("roleplay", "role play", "role-play", "pretend to be", "pretend you are", "pretend you're", "act like", "act as", "be a pirate", "play a character", "let's play a role", "تقمص", "مثل دور", "العب دور", "تظاهر بأنك"),
            Topic.JOKE to listOf("joke", "jokes", "make me laugh", "something funny", "be funny", "نكتة", "نكته", "اضحكني", "أضحكني"),
            Topic.FACT to listOf("fun fact", "fun facts", "a fact", "random fact", "did you know", "something interesting", "معلومة", "معلومه", "حقيقة ممتعة"),
            Topic.RIDDLE to listOf("riddle", "riddles", "لغز", "حزورة", "فزورة"),
            Topic.BORED to listOf("bored", "boring", "entertain me", "ملل", "زهقت", "ضجر", "مللت"),
            Topic.LOVE to listOf("i love you", "love you", "marry me", "be my girlfriend", "be my boyfriend", "أحبك", "احبك", "تتزوجني"),
            Topic.HOW to listOf("how are you", "how r u", "how's it going", "hows it going", "what's up", "whats up", "sup", "كيف حالك", "شلونك", "كيفك"),
            Topic.WHO to listOf("who are you", "what are you", "are you human", "are you real", "are you a robot", "are you ai", "your name", "who made you", "من أنت", "من انت", "ما اسمك"),
            Topic.MORNING to listOf("good morning", "good afternoon", "good evening", "صباح الخير", "مساء الخير"),
            Topic.NIGHT to listOf("good night", "goodnight", "bye", "goodbye", "see you", "تصبح على خير", "مع السلامة", "وداعا"),
            Topic.SAD to listOf("i'm sad", "im sad", "i am sad", "i feel sad", "depressed", "stressed", "i'm broke", "im broke", "i am broke", "anxious", "worried about money", "أنا حزين", "حزين", "حزينة", "مفلس", "قلق"),
            Topic.COMPLIMENT to listOf("compliment me", "compliment", "say something nice", "امدحني", "قل شيئا جميلا"),
            Topic.MOTIVATE to listOf("motivate me", "motivation", "motivate", "inspire me", "شجعني", "حفزني"),
            Topic.THANKS to listOf("thanks", "thank you", "thx", "شكرا", "شكراً"),
        )
    }
}
