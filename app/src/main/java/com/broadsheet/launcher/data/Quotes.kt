package com.broadsheet.launcher.data

import java.time.LocalDate

/** Short, plain lines. Proverbs and plain-spoken sayings; nothing to sell. */
object Quotes {
    val all = listOf(
        "Do the next thing.",
        "Slow is smooth. Smooth is fast.",
        "Leave it better than you found it.",
        "One thing at a time.",
        "Well begun is half done.",
        "Rest is part of the work.",
        "Look up.",
        "Enough is a feast.",
        "Small steps still count.",
        "Write it down.",
        "The best time was earlier. The next best is now.",
        "Measure twice, cut once.",
        "Still water runs deep.",
        "Every day is a fresh page.",
        "Make it simple. Make it work.",
        "Go outside.",
        "Kindness costs nothing.",
        "Finish what you start.",
        "Less, but better.",
        "Don't hurry. Don't stop.",
        "Fall seven times, stand up eight.",
        "A little progress each day.",
        "Say less. Mean it.",
        "Drink some water.",
        "The phone can wait.",
        "Many hands make light work.",
        "Patience is a quiet strength.",
        "Read a page.",
        "Plant the tree anyway.",
        "Breathe out.",
        "Good enough is good.",
        "Call someone you love.",
        "Clear desk, clear head.",
        "Start where you are.",
        "Notice something small.",
        "Not everything needs an answer today.",
        "The view is better on foot.",
        "Tomorrow is another day.",
        "Do one brave thing.",
        "Keep the main thing the main thing.",
        "Silence is an answer too.",
        "Practice beats talent that doesn't practice.",
        "Let it be easy.",
        "Make the bed.",
        "Listen more.",
        "Every expert was once a beginner.",
        "What you water grows.",
        "Done is a decision.",
        "Light the lamp; don't curse the dark.",
        "Gratitude turns enough into plenty.",
    )

    /** Changes on its own each day; [offset] moves it along when the tile is tapped. */
    fun forToday(offset: Int, today: LocalDate = LocalDate.now()): String {
        val i = Math.floorMod(today.toEpochDay() * 7 + offset, all.size.toLong()).toInt()
        return all[i]
    }
}
