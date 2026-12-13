package com.aikeyboard.grammar

import android.content.res.AssetManager

/**
 * Loads the bundled, reviewed English dictionary into the offline spell index.
 * Call once when the keyboard service/engine is initialized, not on every keystroke.
 */
object OfflineGrammarDictionary {
    const val ASSET_PATH = "grammar/en_frequency.tsv"

    fun load(engine: OfflineGrammarEngine, assets: AssetManager) {
        assets.open(ASSET_PATH).use(engine::loadFrequencyDictionary)
    }
}
