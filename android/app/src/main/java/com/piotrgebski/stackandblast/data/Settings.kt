package com.piotrgebski.stackandblast.data

import com.piotrgebski.stackandblast.model.GameConstants

/** The player's choices on the Settings screen. */
class Settings(store: KeyValueStore) {
    var sound by store.boolean("sound", true)
    var music by store.boolean("music", true)
    var haptics by store.boolean("haptics", true)
    var colorBlind by store.boolean("colorBlind")

    /** Board size for the next Classic game; a running game keeps its own. */
    var gridSize by store.int("gridSize", GameConstants.DEFAULT_GRID_SIZE)
    var skinId by store.string("skin", "default")

    /** Off until the player turns it on: nobody gets notifications they didn't ask for. */
    var reminder by store.boolean("reminder")
    var hasSeenOnboarding by store.boolean("hasSeenOnboarding")
    var hasCompletedTutorial by store.boolean("hasCompletedTutorial")
}
