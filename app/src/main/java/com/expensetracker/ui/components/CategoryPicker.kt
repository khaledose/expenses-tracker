package com.expensetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.expensetracker.R
import com.expensetracker.domain.model.CategoryRecord

/**
 * Round category glyph: the stored color as the fill and the stored icon in
 * white. Both are user data, so they are read from the row rather than from the
 * theme; only palette colors are offered in the editor.
 */
@Composable
fun CategorySwatch(
    iconKey: String,
    colorHex: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    val background = CategoryVisuals.color(
        hex = colorHex,
        fallback = MaterialTheme.colorScheme.primary,
    )
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(CategoryVisuals.iconRes(iconKey)),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.55f),
        )
    }
}

/**
 * Shared category picker for the review, transaction, and budget surfaces.
 *
 * Deliberately Hilt-free: callers pass the active categories and react to
 * [onSelect]. Rows show the authored swatch plus the name, so the choice is
 * never color-only. [includeNone] adds an explicit "None" option for filters
 * and manual entry; [excludeCategoryId] omits a row (for example the category
 * being deleted).
 */
@Composable
fun CategoryPicker(
    categories: List<CategoryRecord>,
    selectedCategoryId: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Category",
    placeholder: String = "Choose a category",
    includeNone: Boolean = false,
    noneLabel: String = "None",
    excludeCategoryId: String? = null,
    error: String? = null,
    enabled: Boolean = true,
    testTag: String = "category_picker",
) {
    var expanded by remember { mutableStateOf(false) }
    val options = categories.filter { it.id != excludeCategoryId }
    val selected = options.firstOrNull { it.id == selectedCategoryId }
    val value = when {
        selected != null -> selected.name
        selectedCategoryId == null && includeNone -> noneLabel
        else -> placeholder
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(testTag)
                    .semantics { contentDescription = "$label: $value" },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                if (selected != null) {
                    CategorySwatch(
                        iconKey = selected.icon,
                        colorHex = selected.color,
                        size = 32.dp,
                    )
                }
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (selected != null) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                )
                Icon(
                    painter = painterResource(R.drawable.ic_expand_more),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                if (includeNone) {
                    DropdownMenuItem(
                        text = { Text(noneLabel) },
                        onClick = {
                            onSelect(null)
                            expanded = false
                        },
                        modifier = Modifier.testTag("${testTag}_none"),
                    )
                }
                options.forEach { category ->
                    DropdownMenuItem(
                        text = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CategorySwatch(
                                    iconKey = category.icon,
                                    colorHex = category.color,
                                    size = 28.dp,
                                )
                                Text(
                                    text = category.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        trailingIcon = if (category.id == selectedCategoryId) {
                            {
                                Icon(
                                    painter = painterResource(R.drawable.ic_check),
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else {
                            null
                        },
                        onClick = {
                            onSelect(category.id)
                            expanded = false
                        },
                        modifier = Modifier.testTag("${testTag}_option_${category.id}"),
                    )
                }
            }
        }
        error?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
