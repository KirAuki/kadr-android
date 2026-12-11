package ru.kadr.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal enum class CollectionTab { Saved, Rated, People }

/** Screens 08 and 09: one collection with the tabs «Посмотреть», «Оценки» and «Люди», latest changes first. */
internal fun LazyListScope.collectionItems(
    lib: Library, tab: CollectionTab, onTab: (CollectionTab) -> Unit, open: (Int) -> Unit,
    unsave: (Film) -> Unit, editRating: (Int) -> Unit, findFilm: () -> Unit, rateFirst: () -> Unit,
    openPerson: (String) -> Unit, removePerson: (FavoritePerson) -> Unit,
) {
    val showRated = tab == CollectionTab.Rated
    item { ScreenTitle("Моя коллекция") }
    item {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(SurfaceColor).padding(5.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            TabLabel("Посмотреть · ${lib.saved.size}", tab == CollectionTab.Saved, Modifier.weight(1f)) { onTab(CollectionTab.Saved) }
            TabLabel("Оценки · ${lib.ratings.size}", showRated, Modifier.weight(1f)) { onTab(CollectionTab.Rated) }
            TabLabel("Люди · ${lib.favorites.size}", tab == CollectionTab.People, Modifier.weight(1f)) { onTab(CollectionTab.People) }
        }
    }
    if (tab == CollectionTab.People) {
        if (lib.favorites.isEmpty()) item {
            EmptyState(R.drawable.spark, "Пока нет любимых", "Нажмите на актёра или режиссёра в карточке фильма.",
                "Найти фильм", findFilm)
        }
        items(lib.favorites, key = { "p" + it.id }) { person ->
            FavoriteRow(person, lib.index.byPerson[person.id]?.size ?: 0, { openPerson(person.id) }) { removePerson(person) }
        }
        return
    }
    val ids = if (showRated) lib.ratingOrder else lib.savedOrder
    val list = ids.mapNotNull(lib::film)
    if (list.isEmpty()) item {
        if (showRated) EmptyState(R.drawable.spark, "Пока без оценок", "По ним строится подборка.",
            "Оценить знакомые фильмы", rateFirst)
        else EmptyState(R.drawable.bookmark, "Здесь будут ваши планы на вечер", "Сохраняйте фильмы на потом.",
            "Найти фильм", findFilm)
    }
    items(list, key = { (if (showRated) "r" else "s") + it.id }) { film ->
        Column {
            if (showRated) CollectionRow(film, lib.ratings[film.id], { open(film.id) }) {
                SquareButton(R.drawable.nav_settings, "Изменить оценку «${film.title}»", { editRating(film.id) })
            } else CollectionRow(film, null, { open(film.id) }) {
                SquareButton(R.drawable.bookmark_on, "Убрать «${film.title}» из списка", { unsave(film) },
                    tint = Accent, container = AccentTint)
            }
            HorizontalDivider(Modifier.padding(top = 12.dp), color = LineColor)
        }
    }
}

@Composable
private fun TabLabel(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Text(label, modifier.clip(RoundedCornerShape(14.dp)).background(if (selected) AccentTint else SurfaceColor)
        .selectable(selected, role = Role.Tab, onClick = onClick).heightIn(min = 48.dp)
        .wrapContentHeight(Alignment.CenterVertically).padding(horizontal = 8.dp),
        color = if (selected) Accent else TextMuted, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun CollectionRow(film: Film, rating: Double?, open: () -> Unit, action: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = open),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Poster(film, Modifier.size(64.dp, 80.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(film.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(film.metadata(compact = true), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                if (rating != null) StarLine(rating)
            }
        }
        action()
    }
}

/** Compact row for one-column layouts at large font sizes. */
@Composable
internal fun MovieRow(film: Film, rating: Double?, saved: Boolean, open: () -> Unit) {
    Surface(onClick = open, color = SurfaceColor, contentColor = TextMain, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Poster(film, Modifier.size(64.dp, 80.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(film.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(film.metadata(compact = true), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                if (rating != null) StarLine(rating)
            }
            if (saved) Icon(painterResource(R.drawable.bookmark_on), "В списке «Посмотреть»", tint = Accent)
        }
    }
}
