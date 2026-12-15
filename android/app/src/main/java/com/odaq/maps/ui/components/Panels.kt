package com.odaq.maps.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odaq.maps.BuildConfig
import com.odaq.maps.data.local.FavoriteRouteEntity
import com.odaq.maps.data.local.RecentSearchEntity
import com.odaq.maps.data.local.SavedPlaceEntity
import com.odaq.maps.data.local.TripStatEntity
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.MapThemeMode
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.OfflineRegionSpec
import com.odaq.maps.data.model.OfflineRegionStatus
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.model.PoiCategory
import com.odaq.maps.data.model.TrafficProviderStatus
import com.odaq.maps.data.model.TransportMode
import com.odaq.maps.ui.MainSheetMode
import com.odaq.maps.ui.OdaqUiState
import com.odaq.maps.ui.theme.OdaqBrandMark
import com.odaq.maps.ui.theme.OdaqColors
import com.odaq.maps.util.GeoMath
import com.odaq.maps.util.OdaqStrings
import java.util.Locale

@Composable
fun ExploreAndSearchPanel(
    state: OdaqUiState,
    recentSearches: List<RecentSearchEntity>,
    savedPlaces: List<SavedPlaceEntity>,
    isDark: Boolean,
    onSearchFocus: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onVoiceSearch: () -> Unit,
    onCategoryClick: (PoiCategory) -> Unit,
    onSelectPlace: (PlaceResult) -> Unit,
    onQuickHome: () -> Unit,
    onQuickWork: () -> Unit,
    onSaveParkedCar: () -> Unit,
    onNavParkedCar: () -> Unit,
    onOpenOffline: () -> Unit,
    onOpenSavedHub: () -> Unit,
    onOpenSettings: () -> Unit,
    onCloseSearch: () -> Unit
) {
    val strings = OdaqStrings.of(state.language)
    val hasParkedCar = savedPlaces.any { it.type == "PARKED_CAR" }
    val isSearchMode = state.sheetMode == MainSheetMode.SEARCH
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(isSearchMode) {
        if (isSearchMode) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = if (isSearchMode) 12.dp else 14.dp)
    ) {
        // Show brand header only in EXPLORE mode so SEARCH mode maximizes room above the keyboard
        if (!isSearchMode) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OdaqBrandMark(size = 26.dp, isDark = isDark)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "ODAQ MAPS",
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onOpenOffline, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = strings.offlineMaps, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onOpenSavedHub, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Bookmark, contentDescription = strings.favorites, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Settings, contentDescription = strings.settings, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // Search Input with Back arrow in Search mode + Voice Button + Clear Button
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = {
                if (!isSearchMode) onSearchFocus()
                onQueryChange(it)
            },
            placeholder = { Text(strings.searchHint, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp) },
            leadingIcon = {
                if (isSearchMode) {
                    IconButton(onClick = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        onCloseSearch()
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
                    }
                } else {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = OdaqColors.OdaqBlue)
                }
            },
            trailingIcon = {
                Row {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                        }
                    }
                    IconButton(onClick = onVoiceSearch) {
                        Icon(Icons.Rounded.Mic, contentDescription = "Voice Search", tint = OdaqColors.OdaqBlue)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                onSubmitSearch()
                keyboardController?.hide()
            }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { focusState ->
                    if (focusState.isFocused && !isSearchMode) {
                        onSearchFocus()
                    }
                }
        )

        if (!isSearchMode) {
            Spacer(Modifier.height(10.dp))

            // Quick Shortcuts: Home, Work, Parked Car
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickShortcutChip(Icons.Rounded.Home, strings.home, onQuickHome, Modifier.weight(1f))
                QuickShortcutChip(Icons.Rounded.Work, strings.work, onQuickWork, Modifier.weight(1f))
                QuickShortcutChip(
                    Icons.Rounded.LocalParking,
                    if (hasParkedCar) strings.navigateToCar else strings.parkedCar,
                    if (hasParkedCar) onNavParkedCar else onSaveParkedCar,
                    Modifier.weight(1.2f)
                )
            }

            Spacer(Modifier.height(10.dp))

            // Nearby Categories Row (Restoran, Kafe, Eczane, Hastane, AVM, Benzinlik)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PoiCategory.entries.forEach { cat ->
                    val selected = state.activeCategory == cat
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) OdaqColors.OdaqBlue else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onCategoryClick(cat) }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = if (state.language == AppLanguage.TURKISH) cat.trLabel else cat.enLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Traffic status micro-bar
            Spacer(Modifier.height(10.dp))
            TrafficStatusStrip(state = state, onOpenSettings = onOpenSettings)
        } else {
            // Compact category chips inside active Search mode
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PoiCategory.entries.forEach { cat ->
                    val selected = state.activeCategory == cat
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) OdaqColors.OdaqBlue else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                keyboardController?.hide()
                                onCategoryClick(cat)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (state.language == AppLanguage.TURKISH) cat.trLabel else cat.enLabel,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Full scrollable Search Results or Recent Searches cleanly visible above keyboard
            Spacer(Modifier.height(8.dp))
            if (state.isSearching) {
                Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = OdaqColors.OdaqBlue, modifier = Modifier.size(26.dp))
                }
            } else if (state.searchResults.isNotEmpty()) {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(state.searchResults, key = { it.id }) { place ->
                        PlaceRowItem(place = place, language = state.language) {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            onSelectPlace(place)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    }
                }
            } else if (state.searchQuery.length >= 2) {
                Column(modifier = Modifier.padding(vertical = 12.dp)) {
                    Text(
                        text = strings.noResults,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (state.tomTomApiKey.isBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (state.language == AppLanguage.TURKISH)
                                "İpucu: Daha geniş sanayi/işletme araması için Ayarlar'dan ücretsiz TomTom API anahtarı ekleyebilirsiniz."
                            else
                                "Tip: Add a free TomTom API key in Settings for broader commercial business search.",
                            color = OdaqColors.OdaqBlue,
                            fontSize = 11.5.sp,
                            modifier = Modifier.clickable {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                onOpenSettings()
                            }
                        )
                    }
                }
            } else if (recentSearches.isNotEmpty()) {
                Text(
                    text = strings.recentSearches,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    items(recentSearches, key = { it.query }) { rec ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    onSelectPlace(
                                        PlaceResult(
                                            id = "rec_${rec.lat}_${rec.lon}",
                                            name = rec.placeName,
                                            address = rec.address,
                                            lat = rec.lat,
                                            lon = rec.lon
                                        )
                                    )
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rec.placeName, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (rec.address.isNotBlank()) {
                                    Text(rec.address, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrafficStatusStrip(state: OdaqUiState, onOpenSettings: () -> Unit) {
    val strings = OdaqStrings.of(state.language)
    val (dotColor, label) = when {
        !state.isOnline -> OdaqColors.TrafficOrange to strings.trafficOfflineNote
        state.trafficState.status == TrafficProviderStatus.ACTIVE_TOMTOM -> {
            val ts = state.trafficState.lastUpdatedMillis?.let { " • ${GeoMath.formatTimestamp(it)}" }.orEmpty()
            val incCount = state.trafficState.incidents.size
            OdaqColors.TrafficGreen to "${strings.trafficActive}$ts (${incCount})"
        }
        state.trafficState.status == TrafficProviderStatus.QUOTA_EXCEEDED ->
            OdaqColors.TrafficOrange to strings.trafficQuotaReached
        else -> OdaqColors.SlateTextDark to strings.trafficNeedsKey
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .clickable { onOpenSettings() }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Icon(Icons.Rounded.Traffic, null, tint = dotColor, modifier = Modifier.size(15.dp))
    }
}

@Composable
fun PlaceDetailPanel(
    place: PlaceResult,
    isFavorite: Boolean,
    language: AppLanguage,
    onDirections: () -> Unit,
    onAddStop: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSetHome: () -> Unit,
    onSetWork: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val strings = OdaqStrings.of(language)

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(place.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    place.address.ifBlank { String.format(Locale.US, "%.5f, %.5f", place.lat, place.lon) },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Close")
            }
        }

        // Real OSM metadata (only displayed if actually present — NEVER fabricated!)
        if (!place.openingHours.isNullOrBlank() || !place.phone.isNullOrBlank() || !place.website.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                place.openingHours?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Schedule, null, tint = OdaqColors.OdaqBlue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("${strings.openingHours}: $it", fontSize = 12.sp)
                    }
                }
                place.phone?.let { phone ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable {
                            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                        }
                    ) {
                        Icon(Icons.Rounded.Call, null, tint = OdaqColors.OdaqBlue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("${strings.phone}: $phone", fontSize = 12.sp, color = OdaqColors.OdaqBlue)
                    }
                }
                place.website?.let { url ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable {
                            val normalized = if (url.startsWith("http")) url else "https://$url"
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized))) }
                        }
                    ) {
                        Icon(Icons.Rounded.Language, null, tint = OdaqColors.OdaqBlue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(url, fontSize = 12.sp, color = OdaqColors.OdaqBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onDirections,
                colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1.3f)
            ) {
                Icon(Icons.Rounded.Directions, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.directions, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onAddStop,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.AddLocationAlt, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(4.dp))
                Text(strings.addStop, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickShortcutChip(
                if (isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                if (isFavorite) strings.removeFavorite else strings.saveFavorite,
                onToggleFavorite
            )
            QuickShortcutChip(Icons.Rounded.Share, strings.shareLocation, {
                val shareText = "${place.name}\n${place.address}\nhttps://www.openstreetmap.org/?mlat=${place.lat}&mlon=${place.lon}#map=16/${place.lat}/${place.lon}"
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, shareText)
                }
                context.startActivity(Intent.createChooser(shareIntent, strings.shareLocation))
            })
            QuickShortcutChip(Icons.Rounded.Home, strings.setHome, onSetHome)
            QuickShortcutChip(Icons.Rounded.Work, strings.setWork, onSetWork)
        }
    }
}

@Composable
fun RoutePreviewPanel(
    state: OdaqUiState,
    onSelectMode: (TransportMode) -> Unit,
    onToggleTolls: (Boolean) -> Unit,
    onToggleHighways: (Boolean) -> Unit,
    onToggleFerries: (Boolean) -> Unit,
    onSelectRoute: (Int) -> Unit,
    onSaveRoute: () -> Unit,
    onClearStops: () -> Unit,
    onStartNavigation: () -> Unit,
    onBack: () -> Unit
) {
    val strings = OdaqStrings.of(state.language)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    state.selectedPlace?.name ?: strings.directions,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (state.intermediateStops.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "+${state.intermediateStops.size} ${strings.addStop}",
                            fontSize = 11.sp,
                            color = OdaqColors.OdaqBlue
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "×",
                            color = OdaqColors.TrafficRed,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { onClearStops() }
                        )
                    }
                }
            }
            IconButton(onClick = onSaveRoute, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.BookmarkBorder, contentDescription = strings.saveRoute)
            }
        }

        Spacer(Modifier.height(10.dp))

        // Transport Mode Selector (Drive / Walk / Bike)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ModeChip(Icons.Rounded.DirectionsCar, strings.drive, state.routeOptions.mode == TransportMode.DRIVE, Modifier.weight(1f)) {
                onSelectMode(TransportMode.DRIVE)
            }
            ModeChip(Icons.AutoMirrored.Rounded.DirectionsWalk, strings.walk, state.routeOptions.mode == TransportMode.WALK, Modifier.weight(1f)) {
                onSelectMode(TransportMode.WALK)
            }
            ModeChip(Icons.AutoMirrored.Rounded.DirectionsBike, strings.bike, state.routeOptions.mode == TransportMode.BIKE, Modifier.weight(1f)) {
                onSelectMode(TransportMode.BIKE)
            }
        }

        Spacer(Modifier.height(10.dp))

        // Route Avoidance Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToggleChip(strings.avoidTolls, state.routeOptions.avoidTolls) { onToggleTolls(!state.routeOptions.avoidTolls) }
            ToggleChip(strings.avoidHighways, state.routeOptions.avoidHighways) { onToggleHighways(!state.routeOptions.avoidHighways) }
            ToggleChip(strings.avoidFerries, state.routeOptions.avoidFerries) { onToggleFerries(!state.routeOptions.avoidFerries) }
        }

        Spacer(Modifier.height(12.dp))

        if (state.isRouting) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = OdaqColors.OdaqBlue)
            }
        } else if (state.routes.isNotEmpty()) {
            state.routes.forEachIndexed { idx, route ->
                RouteOptionCard(
                    route = route,
                    selected = idx == state.selectedRouteIndex,
                    language = state.language,
                    onClick = { onSelectRoute(idx) }
                )
                Spacer(Modifier.height(8.dp))
            }

            Spacer(Modifier.height(6.dp))
            Button(
                onClick = onStartNavigation,
                colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Icon(Icons.Rounded.Navigation, null)
                Spacer(Modifier.width(8.dp))
                Text(strings.startNavigation, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun RouteOptionCard(
    route: NavigationRoute,
    selected: Boolean,
    language: AppLanguage,
    onClick: () -> Unit
) {
    val borderColor = if (selected) OdaqColors.OdaqBlue else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) OdaqColors.OdaqBlue.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .border(1.5.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    GeoMath.formatDuration(route.durationSeconds, language),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        route.trafficDelaySeconds >= 420 -> OdaqColors.TrafficRed
                        route.trafficDelaySeconds >= 120 -> OdaqColors.TrafficOrange
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    GeoMath.formatDistance(route.distanceMeters, language),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (route.trafficDelaySeconds >= 60) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "+${route.trafficDelaySeconds / 60} dk",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = OdaqColors.TrafficOrange
                    )
                }
            }
            Text(
                "${route.summary} • ${route.source}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            GeoMath.formatEta(route.durationSeconds),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = OdaqColors.OdaqBlue
        )
    }
}

@Composable
fun OfflineMapsPanel(
    regions: List<OfflineRegionStatus>,
    isOnline: Boolean,
    language: AppLanguage,
    onDownload: (OfflineRegionSpec, Float) -> Unit,
    onDelete: (OfflineRegionSpec) -> Unit,
    onBack: () -> Unit
) {
    val strings = OdaqStrings.of(language)
    val density = LocalDensity.current.density
    val totalMb = regions.sumOf { it.sizeBytes } / (1024.0 * 1024.0)

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(strings.offlineMaps, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    String.format(Locale.US, "%.1f MB", totalMb),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!isOnline) {
            Spacer(Modifier.height(6.dp))
            Text(strings.trafficOfflineNote, fontSize = 12.sp, color = OdaqColors.TrafficOrange)
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(regions, key = { it.spec.id }) { item ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        .padding(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (language == AppLanguage.TURKISH) item.spec.nameTr else item.spec.nameEn,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            val detail = if (item.isDownloaded) {
                                val mb = String.format(Locale.US, "%.1f MB", item.sizeBytes / (1024.0 * 1024.0))
                                "$mb • ${item.poiCount} POI • ${item.roadNodesCount} yol düğümü"
                            } else {
                                "~${item.spec.estimatedMb} MB (Vektör Harita + Arama + Rota)"
                            }
                            Text(detail, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        when {
                            item.isDownloading -> {
                                Text("${item.progressPercent}%", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = OdaqColors.OdaqBlue)
                            }
                            item.isDownloaded -> {
                                Row {
                                    IconButton(onClick = { onDownload(item.spec, density) }, enabled = isOnline) {
                                        Icon(Icons.Rounded.CloudDownload, contentDescription = strings.update, tint = OdaqColors.OdaqBlue)
                                    }
                                    IconButton(onClick = { onDelete(item.spec) }) {
                                        Icon(Icons.Rounded.Delete, contentDescription = strings.delete, tint = OdaqColors.TrafficRed)
                                    }
                                }
                            }
                            else -> {
                                Button(
                                    onClick = { onDownload(item.spec, density) },
                                    enabled = isOnline,
                                    colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(strings.download, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    if (item.isDownloading) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { item.progressPercent / 100f },
                            color = OdaqColors.OdaqBlue,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp))
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SavedHubPanel(
    savedPlaces: List<SavedPlaceEntity>,
    favoriteRoutes: List<FavoriteRouteEntity>,
    tripStats: List<TripStatEntity>,
    language: AppLanguage,
    onSelectSavedPlace: (SavedPlaceEntity) -> Unit,
    onOpenFavoriteRoute: (FavoriteRouteEntity) -> Unit,
    onDeleteFavoriteRoute: (Long) -> Unit,
    onSaveParkedCar: () -> Unit,
    onBack: () -> Unit
) {
    val strings = OdaqStrings.of(language)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Spacer(Modifier.width(6.dp))
            Text("${strings.favorites} & ${strings.tripStats}", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }

        Spacer(Modifier.height(10.dp))

        Button(
            onClick = onSaveParkedCar,
            colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.LocalParking, null)
            Spacer(Modifier.width(8.dp))
            Text(strings.saveParkedCar)
        }

        Spacer(Modifier.height(12.dp))
        Text(strings.favorites, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))

        if (savedPlaces.isEmpty()) {
            Text(strings.noResults, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            savedPlaces.forEach { sp ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectSavedPlace(sp) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = when (sp.type) {
                            "HOME" -> Icons.Rounded.Home
                            "WORK" -> Icons.Rounded.Work
                            "PARKED_CAR" -> Icons.Rounded.LocalParking
                            else -> Icons.Rounded.Bookmark
                        },
                        contentDescription = null,
                        tint = OdaqColors.OdaqBlue,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${sp.name} (${sp.type})", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(sp.address, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        if (favoriteRoutes.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                if (language == AppLanguage.TURKISH) "Favori Rotalar" else "Favorite Routes",
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            favoriteRoutes.forEach { fr ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenFavoriteRoute(fr) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Directions, null, tint = OdaqColors.OdaqBlue, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(fr.title, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { onDeleteFavoriteRoute(fr.id) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.Delete, null, tint = OdaqColors.TrafficRed, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(strings.tripStats, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        if (tripStats.isEmpty()) {
            Text(
                if (language == AppLanguage.TURKISH) "Henüz tamamlanan yolculuk yok." else "No completed trips yet.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val totalKm = tripStats.sumOf { it.distanceMeters } / 1000.0
            val totalMin = tripStats.sumOf { it.durationSeconds } / 60
            Text(
                String.format(Locale.US, "%.1f km • %d dk (%d)", totalKm, totalMin, tripStats.size),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = OdaqColors.OdaqBlue
            )
            tripStats.take(5).forEach { stat ->
                Text(
                    "${stat.destinationName} — ${GeoMath.formatDistance(stat.distanceMeters, language)}, max ${stat.maxSpeedKmh.toInt()} km/s",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
fun SettingsPanel(
    state: OdaqUiState,
    onLanguageChange: (AppLanguage) -> Unit,
    onThemeChange: (MapThemeMode) -> Unit,
    onLayerChange: (MapLayerType) -> Unit,
    onTrafficToggle: (Boolean) -> Unit,
    onVoiceToggle: (Boolean) -> Unit,
    onSpeedAlertToggle: (Boolean) -> Unit,
    onBatterySaverToggle: (Boolean) -> Unit,
    onHistoryToggle: (Boolean) -> Unit,
    onSaveTomTomKey: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
    onClearData: () -> Unit,
    onBack: () -> Unit
) {
    val strings = OdaqStrings.of(state.language)
    var keyDraft by remember(state.tomTomApiKey) { mutableStateOf(state.tomTomApiKey) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Spacer(Modifier.width(6.dp))
            Text("${strings.settings} — v${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }

        // Language TR / EN
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ToggleChip("Türkçe", state.language == AppLanguage.TURKISH, Modifier.weight(1f)) {
                onLanguageChange(AppLanguage.TURKISH)
            }
            ToggleChip("English", state.language == AppLanguage.ENGLISH, Modifier.weight(1f)) {
                onLanguageChange(AppLanguage.ENGLISH)
            }
        }

        // Theme Mode (Auto / Light / Dark)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ToggleChip(strings.themeAuto, state.themeMode == MapThemeMode.AUTO, Modifier.weight(1f)) { onThemeChange(MapThemeMode.AUTO) }
            ToggleChip(strings.themeLight, state.themeMode == MapThemeMode.LIGHT, Modifier.weight(1f)) { onThemeChange(MapThemeMode.LIGHT) }
            ToggleChip(strings.themeDark, state.themeMode == MapThemeMode.DARK, Modifier.weight(1f)) { onThemeChange(MapThemeMode.DARK) }
        }

        // Map Layer (3D / 2D / Satellite)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ToggleChip(strings.layer3d, state.mapLayer == MapLayerType.VECTOR_3D, Modifier.weight(1f)) { onLayerChange(MapLayerType.VECTOR_3D) }
            ToggleChip(strings.layer2d, state.mapLayer == MapLayerType.VECTOR_2D, Modifier.weight(1f)) { onLayerChange(MapLayerType.VECTOR_2D) }
            ToggleChip(strings.layerSatellite, state.mapLayer == MapLayerType.SATELLITE, Modifier.weight(1f)) { onLayerChange(MapLayerType.SATELLITE) }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

        // Feature Toggles
        SettingSwitchRow(strings.liveTraffic, state.trafficOverlayEnabled, onTrafficToggle)
        SettingSwitchRow(strings.voiceGuidance, state.voiceEnabled, onVoiceToggle)
        SettingSwitchRow(strings.speedAlerts, state.speedAlertsEnabled, onSpeedAlertToggle)
        SettingSwitchRow(strings.batterySaver, state.batterySaverEnabled, onBatterySaverToggle)
        SettingSwitchRow(strings.locationHistory, state.locationHistoryEnabled, onHistoryToggle)

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

        // TomTom Free Live Traffic API Key (EncryptedSharedPreferences)
        Text(strings.tomTomKeyLabel, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(
            "Kota: ${state.trafficState.dailyRequestsUsed} / ${state.trafficState.dailyRequestLimit} (Ücretli geçiş kapalı)",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = keyDraft,
            onValueChange = { keyDraft = it },
            placeholder = { Text(strings.tomTomKeyHint, fontSize = 12.sp) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = { onSaveTomTomKey(keyDraft) },
            colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.CheckCircle, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(strings.saveKey)
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

        // Secure Direct-APK Update Checker
        OutlinedButton(
            onClick = onCheckUpdates,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.SystemUpdate, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(strings.checkUpdates)
        }
        state.updateStatusMessage?.let { msg ->
            Text(msg, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state.availableUpdate != null) {
            Button(
                onClick = onInstallUpdate,
                colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("v${state.availableUpdate.versionName} İndir ve Kur (SHA-256)")
            }
        }
        state.updateDownloadProgress?.let { pct ->
            LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
        }

        // Privacy Wipe
        OutlinedButton(
            onClick = onClearData,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.Delete, null, tint = OdaqColors.TrafficRed, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(strings.clearAllData, color = OdaqColors.TrafficRed)
        }

        // Transparent Licenses & Android Auto Notice
        Text(
            "${strings.openLicenses}: OpenStreetMap (ODbL 1.0), MapLibre Native (BSD-2), Valhalla (MIT), OpenFreeMap, EOxCloudless (CC BY 4.0), TomTom Traffic API.",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            strings.androidAutoNote,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = OdaqColors.OdaqBlue)
        )
    }
}

@Composable
private fun PlaceRowItem(place: PlaceResult, language: AppLanguage, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Place, null, tint = OdaqColors.OdaqBlue, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(place.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(place.address, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        place.distanceMeters?.let { dist ->
            Spacer(Modifier.width(8.dp))
            Text(GeoMath.formatDistance(dist, language), fontSize = 11.sp, color = OdaqColors.OdaqBlue, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun QuickShortcutChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = OdaqColors.OdaqBlue, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ModeChip(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) OdaqColors.OdaqBlue else MaterialTheme.colorScheme.surfaceVariant)
            .clickable { onClick() }
            .padding(vertical = 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun ToggleChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) OdaqColors.OdaqBlue else MaterialTheme.colorScheme.surfaceVariant)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}
