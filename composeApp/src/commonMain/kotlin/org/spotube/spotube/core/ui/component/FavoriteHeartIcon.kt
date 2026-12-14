package org.spotube.spotube.core.ui.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.dp
import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxHeart
import org.spotube.spotube.resources.iconsax.IconsaxHeart2

/** Modern maps both built-in heart vectors to one outline; the selected state must stay filled. */
@Composable
internal fun FavoriteHeartIcon(
    liked: Boolean,
    modifier: Modifier = Modifier.size(24.dp),
    contentDescription: String? = null,
    tint: Color? = null,
) {
    if (liked) {
        Image(
            imageVector = Iconsax.IconsaxHeart2,
            contentDescription = contentDescription,
            modifier = modifier,
            colorFilter = ColorFilter.tint(tint ?: AppTheme.colors.primary),
        )
    } else {
        AppIcon(
            imageVector = Iconsax.IconsaxHeart,
            contentDescription = contentDescription,
            modifier = modifier,
            tint = tint ?: AppTheme.colors.onSurfaceVariant,
        )
    }
}
