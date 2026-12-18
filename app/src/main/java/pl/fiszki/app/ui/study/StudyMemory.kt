package pl.fiszki.app.ui.study

/** The last rating of any review session in this process, for the next [StudyViewModel]. */
class StudyMemory {
    @Volatile var undoToken: String? = null

    @Volatile var lastFailedCardId: Long? = null
}
