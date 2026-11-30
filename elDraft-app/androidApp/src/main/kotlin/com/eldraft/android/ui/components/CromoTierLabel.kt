package com.eldraft.android.ui.components

import androidx.annotation.StringRes
import com.eldraft.android.R
import com.eldraft.domain.profile.CromoTier

/** Nombre visible del nivel del Cromo (`cromo_tier_<nivel>`). */
@StringRes
fun CromoTier.labelRes(): Int = when (this) {
    CromoTier.NOVATO -> R.string.cromo_tier_novato
    CromoTier.TITULAR -> R.string.cromo_tier_titular
    CromoTier.CRACK -> R.string.cromo_tier_crack
    CromoTier.IDOLO -> R.string.cromo_tier_idolo
}
