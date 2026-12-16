package com.odaq.maps.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.DirectionsBoat
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditLocationAlt
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Hotel
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalGroceryStore
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocalMall
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.LocalPharmacy
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subway
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Tram
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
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
import com.odaq.maps.data.model.DistanceUnit
import com.odaq.maps.data.model.MapLayerType
import com.odaq.maps.data.model.MapThemeMode
import com.odaq.maps.data.model.NavigationRoute
import com.odaq.maps.data.model.OfflineComponentState
import com.odaq.maps.data.model.OfflineRegionSpec
import com.odaq.maps.data.model.OfflineRegionStatus
import com.odaq.maps.data.model.PlaceResult
import com.odaq.maps.data.model.PoiCategory
import com.odaq.maps.data.model.RoutePreviewLoadState
import com.odaq.maps.data.model.SearchUiStatus
import com.odaq.maps.data.model.TrafficProviderStatus
import com.odaq.maps.data.model.TransitLeg
import com.odaq.maps.data.model.TransportMode
import com.odaq.maps.navigation.GpsFix
import com.odaq.maps.navigation.TtsLanguageStatus
import com.odaq.maps.ui.MainSheetMode
import com.odaq.maps.ui.OdaqUiState
import com.odaq.maps.ui.theme.OdaqBrandMark
import com.odaq.maps.ui.theme.OdaqColors
import com.odaq.maps.util.GeoMath
import com.odaq.maps.util.OdaqStrings
import kotlinx.coroutines.delay
import java.util.Locale

enum class HomeSheetDetent {
    COLLAPSED,
    HALF,
    EXPANDED
}

@Composable
fun ExploreAndSearchPanel(
    state: OdaqUiState,
    recentSearches: List<RecentSearchEntity>,
    savedPlaces: List<SavedPlaceEntity>,
    isDark: Boolean,
    isWideScreen: Boolean,
    sheetDetent: HomeSheetDetent,
    onCycleDetent: () -> Unit,
    onSearchFocus: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onShowResultsOnMap: () -> Unit,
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
    onCloseSearch: () -> Unit,
    onAddStopAlongRoute: (PlaceResult) -> Unit = {}
) {
    val strings = OdaqStrings.of(state.language)
    val accentBlue = if (isDark) OdaqColors.OdaqBlueLight else OdaqColors.OdaqBlue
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
            .padding(
                start = 14.dp,
                end = 14.dp,
                top = if (!isSearchMode && !isWideScreen) 8.dp else 12.dp,
                bottom = 12.dp
            )
    ) {
        if (!isSearchMode && isWideScreen) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            ) {
                OdaqBrandMark(size = 24.dp, isDark = isDark)
                Spacer(Modifier.width(9.dp))
                Text(
                    text = "odaq Maps",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onOpenOffline, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = strings.offlineMaps, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onOpenSavedHub, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Bookmark, contentDescription = strings.favorites, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Settings, contentDescription = strings.settings, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
        }

        if (!isSearchMode) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f))
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                    .clickable { onSearchFocus() }
                    .padding(horizontal = 14.dp)
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = accentBlue, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = strings.searchHint,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onVoiceSearch, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Mic, contentDescription = "Voice Search", tint = accentBlue, modifier = Modifier.size(20.dp))
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickShortcutChip(Icons.Rounded.Home, strings.home, onQuickHome)
                QuickShortcutChip(Icons.Rounded.Work, strings.work, onQuickWork)
                QuickShortcutChip(
                    Icons.Rounded.LocalParking,
                    if (hasParkedCar) strings.navigateToCar else strings.parkedCar,
                    if (hasParkedCar) onNavParkedCar else onSaveParkedCar
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PoiCategory.entries.forEach { cat ->
                    val selected = state.activeCategory == cat
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) OdaqColors.OdaqBlue else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.82f))
                            .clickable { onCategoryClick(cat) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = categoryIconFor(cat),
                            contentDescription = null,
                            tint = if (selected) Color.White else accentBlue,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (state.language == AppLanguage.TURKISH) cat.trLabel else cat.enLabel,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            TrafficStatusStrip(state = state, onOpenSettings = onOpenSettings)

            if (sheetDetent == HomeSheetDetent.EXPANDED) {
                val favs = savedPlaces.filter { it.type == "FAVORITE" }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (favs.isNotEmpty()) {
                        Text(strings.favorites, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        favs.take(5).forEach { sp ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                    .clickable {
                                        onSelectPlace(PlaceResult(sp.id, sp.name, sp.address, sp.lat, sp.lon, sp.category))
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Bookmark, null, tint = accentBlue, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sp.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (sp.address.isNotBlank()) {
                                        Text(sp.address, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    if (recentSearches.isNotEmpty()) {
                        Text(strings.recentSearches, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        recentSearches.take(6).forEach { rec ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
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
                                    .padding(horizontal = 6.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rec.placeName, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (rec.address.isNotBlank()) {
                                        Text(rec.address, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // === GOOGLE MAPS-GRADE CLEAN SEARCH OVERLAY (ZERO MANUAL SCOPE TABS!) ===
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { onQueryChange(it) },
                textStyle = TextStyle(
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                placeholder = {
                    Text(
                        if (state.isPickingOrigin) strings.changeOriginHint else strings.searchHint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                leadingIcon = {
                    IconButton(onClick = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        onCloseSearch()
                    }) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    } else {
                        IconButton(onClick = onVoiceSearch) {
                            Icon(Icons.Rounded.Mic, contentDescription = "Voice Search", tint = accentBlue)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(26.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    cursorColor = accentBlue,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f),
                    focusedBorderColor = accentBlue.copy(alpha = 0.75f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    focusedLeadingIconColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurface,
                    focusedTrailingIconColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurface
                ),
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

            // Quick shortcuts (Ev, İş, Park Yeri) shown cleanly before typing — collapses once typing
            if (state.searchQuery.trim().length < 2 && !state.isPickingOrigin) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickShortcutChip(Icons.Rounded.Home, strings.home, {
                        keyboardController?.hide()
                        onQuickHome()
                    })
                    QuickShortcutChip(Icons.Rounded.Work, strings.work, {
                        keyboardController?.hide()
                        onQuickWork()
                    })
                    QuickShortcutChip(
                        Icons.Rounded.LocalParking,
                        if (hasParkedCar) strings.navigateToCar else strings.parkedCar,
                        {
                            keyboardController?.hide()
                            if (hasParkedCar) onNavParkedCar() else onSaveParkedCar()
                        }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            if (state.isSearching) {
                LinearProgressIndicator(
                    color = accentBlue,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
                Spacer(Modifier.height(6.dp))
            }

            if (state.searchResults.isNotEmpty()) {
                val alongMap = remember(state.alongRouteResults) {
                    state.alongRouteResults.associateBy { it.place.id }
                }
                val hasCorridorMatch = state.isAlongRouteSearch && state.alongRouteResults.any { it.isOnRouteCorridor }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val headerText = if (state.isAlongRouteSearch) {
                        if (hasCorridorMatch) {
                            if (state.language == AppLanguage.TURKISH)
                                "Rota koridoru & yakını (${state.searchResults.size})"
                            else
                                "Along route & nearby (${state.searchResults.size})"
                        } else {
                            if (state.language == AppLanguage.TURKISH)
                                "Yakındaki yerler (${state.searchResults.size})"
                            else
                                "Nearby places (${state.searchResults.size})"
                        }
                    } else {
                        "${state.searchResults.size} ${strings.resultsCountLabel}"
                    }
                    Text(
                        text = headerText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (!state.isPickingOrigin && !state.isAlongRouteSearch) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(accentBlue.copy(alpha = 0.14f))
                                .clickable {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    onShowResultsOnMap()
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Map, null, tint = accentBlue, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = strings.showOnMap,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = accentBlue
                            )
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {
                    items(state.searchResults, key = { it.id }) { place ->
                        val alongInfo = alongMap[place.id]
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                PlaceRowItem(
                                    place = place,
                                    language = state.language,
                                    distanceUnit = state.distanceUnit,
                                    accentBlue = accentBlue
                                ) {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    onSelectPlace(place)
                                }
                            }
                            if (alongInfo != null && state.activeNav != null) {
                                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 6.dp)) {
                                    Text(
                                        text = if (alongInfo.isOnRouteCorridor) {
                                            if (state.language == AppLanguage.TURKISH) "Rota üzeri" else "On route"
                                        } else {
                                            if (state.language == AppLanguage.TURKISH) "Yakında" else "Nearby"
                                        },
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (alongInfo.isOnRouteCorridor) OdaqColors.TrafficGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    TextButton(
                                        onClick = {
                                            focusManager.clearFocus()
                                            keyboardController?.hide()
                                            onAddStopAlongRoute(place)
                                        }
                                    ) {
                                        Text(
                                            text = "+ ${strings.addStop}",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = accentBlue
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f))
                    }
                }
            } else if (!state.isSearching && state.searchStatus == SearchUiStatus.NETWORK_ERROR) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                ) {
                    Text(
                        text = if (state.language == AppLanguage.TURKISH)
                            "Arama servislerine ulaşılamadı. Bağlantınızı kontrol edin."
                        else
                            "Could not reach search services. Check your connection.",
                        color = OdaqColors.TrafficOrange,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onSubmitSearch) {
                        Text(
                            text = if (state.language == AppLanguage.TURKISH) "Tekrar Dene" else "Retry",
                            color = accentBlue,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else if (!state.isSearching && (state.searchStatus == SearchUiStatus.NO_RESULTS || state.searchQuery.trim().length >= 2)) {
                Text(
                    text = strings.noResults,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(vertical = 14.dp)
                )
            } else if (!state.isSearching && recentSearches.isNotEmpty()) {
                Text(
                    text = strings.recentSearches,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {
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
                                Text(rec.placeName, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (rec.address.isNotBlank()) {
                                    Text(rec.address, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
fun MapLayersSheet(
    state: OdaqUiState,
    isDark: Boolean,
    onLayerChange: (MapLayerType) -> Unit,
    onTrafficToggle: (Boolean) -> Unit,
    onThemeChange: (MapThemeMode) -> Unit,
    onClose: () -> Unit
) {
    val strings = OdaqStrings.of(state.language)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = strings.mapTypeTitle,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurface)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ToggleChip(strings.layer3d, state.mapLayer == MapLayerType.VECTOR_3D, Modifier.weight(1f)) { onLayerChange(MapLayerType.VECTOR_3D) }
            ToggleChip(strings.layer2d, state.mapLayer == MapLayerType.VECTOR_2D, Modifier.weight(1f)) { onLayerChange(MapLayerType.VECTOR_2D) }
            ToggleChip(strings.layerSatellite, state.mapLayer == MapLayerType.SATELLITE, Modifier.weight(1f)) { onLayerChange(MapLayerType.SATELLITE) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        Text(
            text = strings.mapDetailsTitle,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SettingSwitchRow(strings.liveTraffic, state.trafficOverlayEnabled, onTrafficToggle)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            ToggleChip(strings.themeAuto, state.themeMode == MapThemeMode.AUTO, Modifier.weight(1f)) { onThemeChange(MapThemeMode.AUTO) }
            ToggleChip(strings.themeLight, state.themeMode == MapThemeMode.LIGHT, Modifier.weight(1f)) { onThemeChange(MapThemeMode.LIGHT) }
            ToggleChip(strings.themeDark, state.themeMode == MapThemeMode.DARK, Modifier.weight(1f)) { onThemeChange(MapThemeMode.DARK) }
            ToggleChip(strings.themeAmoled, state.themeMode == MapThemeMode.AMOLED, Modifier.weight(1f)) { onThemeChange(MapThemeMode.AMOLED) }
        }
    }
}

@Composable
private fun TrafficStatusStrip(state: OdaqUiState, onOpenSettings: () -> Unit) {
    val strings = OdaqStrings.of(state.language)
    val (dotColor, label) = when {
        !state.isOnline -> OdaqColors.TrafficOrange to strings.trafficOfflineNote
        state.maintenanceBanner != null -> OdaqColors.TrafficOrange to state.maintenanceBanner
        state.trafficState.status == TrafficProviderStatus.ACTIVE_TOMTOM -> {
            val ts = state.trafficState.lastUpdatedMillis?.let { " • ${GeoMath.formatTimestamp(it)}" }.orEmpty()
            val incCount = state.trafficState.incidents.size
            OdaqColors.TrafficGreen to "${strings.trafficActive}$ts ($incCount)"
        }
        state.trafficState.status == TrafficProviderStatus.QUOTA_EXCEEDED ->
            OdaqColors.TrafficOrange to strings.trafficQuotaReached
        else -> MaterialTheme.colorScheme.primary to strings.trafficStandby
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .clickable { onOpenSettings() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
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
            fontSize = 11.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Icon(Icons.Rounded.Traffic, null, tint = dotColor, modifier = Modifier.size(16.dp))
    }
}

@Composable
fun PlaceDetailPanel(
    place: PlaceResult,
    isFavorite: Boolean,
    isDark: Boolean,
    language: AppLanguage,
    distanceUnit: DistanceUnit,
    userGps: GpsFix?,
    onDirections: () -> Unit,
    onStartDirect: () -> Unit,
    onAddStop: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSaveCustomName: (String) -> Unit,
    onSetHome: () -> Unit,
    onSetWork: () -> Unit,
    onSetParkedCar: () -> Unit = {},
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val strings = OdaqStrings.of(language)
    val accentBlue = if (isDark) OdaqColors.OdaqBlueLight else OdaqColors.OdaqBlue
    // F19: Live minute-boundary refresh so Open/Closed status updates while panel stays open
    var nowMinuteTick by remember { mutableLongStateOf(System.currentTimeMillis() / 60_000L) }
    LaunchedEffect(place.openingHours) {
        if (place.openingHours.isNullOrBlank()) return@LaunchedEffect
        while (true) {
            val nowMs = System.currentTimeMillis()
            val delayToNextMin = (60_000L - (nowMs % 60_000L)).coerceIn(1_000L, 60_000L)
            delay(delayToNextMin)
            nowMinuteTick = System.currentTimeMillis() / 60_000L
        }
    }
    val openStatus = remember(place.openingHours, nowMinuteTick) {
        GeoMath.parseOsmOpeningHoursStatus(place.openingHours, nowMinuteTick * 60_000L)
    }
    val distanceToPlace = place.distanceMeters ?: userGps?.let {
        GeoMath.distanceMeters(it.lat, it.lon, place.lat, place.lon)
    }
    var showRenameEditor by remember(place.id) { mutableStateOf(false) }
    var customNameDraft by remember(place.id) { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    place.name,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (place.category.isNotBlank()) {
                        Text(
                            text = place.category,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = accentBlue,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(accentBlue.copy(alpha = 0.15f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (openStatus != null) {
                        val badgeColor = if (openStatus) OdaqColors.TrafficGreen else OdaqColors.TrafficRed
                        Text(
                            text = if (openStatus) strings.openNow else strings.closedNow,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeColor,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(badgeColor.copy(alpha = 0.15f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (distanceToPlace != null) {
                        Text(
                            text = GeoMath.formatDistance(distanceToPlace, language, distanceUnit),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                val fullAddressText = place.address.ifBlank { String.format(Locale.US, "%.5f, %.5f", place.lat, place.lon) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("ODAQ Address", "${place.name} — $fullAddressText"))
                        Toast.makeText(context, strings.copied, Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text(
                        fullAddressText,
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copyAddress, tint = accentBlue, modifier = Modifier.size(16.dp))
                }
            }
            IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurface)
            }
        }

        // Real OSM/Overture/TomTom metadata — ONLY shown when genuinely present, NEVER fabricated
        if (!place.openingHours.isNullOrBlank() || !place.phone.isNullOrBlank() || !place.website.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                place.openingHours?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Schedule, null, tint = accentBlue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("${strings.openingHours}: $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                place.phone?.let { phone ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable {
                            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                        }
                    ) {
                        Icon(Icons.Rounded.Call, null, tint = accentBlue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("${strings.phone}: $phone", fontSize = 12.5.sp, color = accentBlue, fontWeight = FontWeight.Medium)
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
                        Icon(Icons.Rounded.Language, null, tint = accentBlue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(url, fontSize = 12.5.sp, color = accentBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // Inline Custom Place Naming Editor (lets user save ANY dropped pin under a custom name for instant future search!)
        if (showRenameEditor) {
            Spacer(Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(strings.customSaveTitle, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                OutlinedTextField(
                    value = customNameDraft,
                    onValueChange = { customNameDraft = it },
                    placeholder = { Text(strings.customNameHint, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    textStyle = TextStyle(fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedBorderColor = accentBlue,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { showRenameEditor = false }) {
                        Text(strings.cancelLabel, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(
                        onClick = {
                            if (customNameDraft.isNotBlank()) {
                                onSaveCustomName(customNameDraft)
                                showRenameEditor = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(strings.saveLabel, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Google Maps Primary Action Row: Yol Tarifi + Başlat
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onDirections,
                colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1.2f).height(46.dp)
            ) {
                Icon(Icons.Rounded.Directions, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.directions, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            OutlinedButton(
                onClick = onStartDirect,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f).height(46.dp)
            ) {
                Icon(Icons.Rounded.Navigation, null, tint = accentBlue, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text(strings.startNow, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = accentBlue)
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            place.phone?.let { phone ->
                QuickShortcutChip(Icons.Rounded.Call, strings.call, {
                    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                })
            }
            QuickShortcutChip(
                if (isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                if (isFavorite) strings.removeFavorite else strings.saveFavorite,
                onToggleFavorite
            )
            QuickShortcutChip(Icons.Rounded.EditLocationAlt, strings.customSaveTitle, {
                showRenameEditor = !showRenameEditor
            })
            QuickShortcutChip(Icons.Rounded.AddLocationAlt, strings.addStop, onAddStop)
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
            QuickShortcutChip(Icons.Rounded.LocalParking, strings.saveParkedCar, onSetParkedCar)
        }
    }
}

@Composable
fun RoutePreviewPanel(
    state: OdaqUiState,
    isDark: Boolean,
    onEditOrigin: () -> Unit,
    onClearOrigin: () -> Unit,
    onSwapOriginDest: () -> Unit,
    onEditDestination: () -> Unit,
    onSelectMode: (TransportMode) -> Unit,
    onToggleTolls: (Boolean) -> Unit,
    onToggleHighways: (Boolean) -> Unit,
    onToggleFerries: (Boolean) -> Unit,
    onSelectRoute: (Int) -> Unit,
    onSaveRoute: () -> Unit,
    onMoveStop: (Int, Int) -> Unit,
    onRemoveStop: (Int) -> Unit,
    onClearStops: () -> Unit,
    onStartNavigation: () -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit = {}
) {
    val strings = OdaqStrings.of(state.language)
    val accentBlue = if (isDark) OdaqColors.OdaqBlueLight else OdaqColors.OdaqBlue

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
            }
            Spacer(Modifier.width(6.dp))
            Text(
                strings.directions,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onSaveRoute, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.BookmarkBorder, contentDescription = strings.saveRoute, tint = MaterialTheme.colorScheme.onSurface)
            }
        }

        Spacer(Modifier.height(8.dp))

        // Google Maps Editable Waypoints Card: Origin (tappable) + Stops + Destination (tappable) + Swap button
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Tappable Origin Row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onEditOrigin() }
                        .padding(vertical = 3.dp)
                ) {
                    Icon(Icons.Rounded.MyLocation, null, tint = accentBlue, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = state.customOrigin?.name ?: strings.originYourLocation,
                        fontSize = 13.5.sp,
                        fontWeight = if (state.customOrigin != null) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (state.customOrigin != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.customOrigin != null) {
                        IconButton(onClick = onClearOrigin, modifier = Modifier.size(22.dp)) {
                            Icon(Icons.Rounded.Close, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        }
                    }
                }

                state.intermediateStops.forEachIndexed { idx, stop ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(accentBlue.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("${idx + 1}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accentBlue)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stop.name,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (idx > 0) {
                            IconButton(onClick = { onMoveStop(idx, -1) }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Rounded.ArrowUpward, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(15.dp))
                            }
                        }
                        if (idx < state.intermediateStops.lastIndex) {
                            IconButton(onClick = { onMoveStop(idx, 1) }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Rounded.ArrowDownward, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(15.dp))
                            }
                        }
                        IconButton(onClick = { onRemoveStop(idx) }, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Rounded.Close, null, tint = OdaqColors.TrafficRed, modifier = Modifier.size(15.dp))
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                // Tappable Destination Row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onEditDestination() }
                        .padding(vertical = 3.dp)
                ) {
                    Icon(Icons.Rounded.Place, null, tint = OdaqColors.TrafficRed, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        state.selectedPlace?.name ?: strings.directions,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.width(6.dp))
            // Google Maps Swap Origin ↔ Destination Button
            IconButton(
                onClick = onSwapOriginDest,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
            ) {
                Icon(Icons.Rounded.SwapVert, contentDescription = strings.swapRoute, tint = accentBlue, modifier = Modifier.size(20.dp))
            }
        }

        Spacer(Modifier.height(10.dp))

        // Transport Mode Selector (Drive / Walk / Bike) + Collapsible Options Pill
        var showRouteOptions by remember {
            mutableStateOf(state.routeOptions.avoidTolls || state.routeOptions.avoidHighways || state.routeOptions.avoidFerries)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            ModeChip(Icons.Rounded.DirectionsCar, strings.drive, state.routeOptions.mode == TransportMode.DRIVE, Modifier.weight(1f)) {
                onSelectMode(TransportMode.DRIVE)
            }
            ModeChip(Icons.Rounded.DirectionsBus, strings.transit, state.routeOptions.mode == TransportMode.TRANSIT, Modifier.weight(1f)) {
                onSelectMode(TransportMode.TRANSIT)
            }
            ModeChip(Icons.AutoMirrored.Rounded.DirectionsWalk, strings.walk, state.routeOptions.mode == TransportMode.WALK, Modifier.weight(1f)) {
                onSelectMode(TransportMode.WALK)
            }
            ModeChip(Icons.AutoMirrored.Rounded.DirectionsBike, strings.bike, state.routeOptions.mode == TransportMode.BIKE, Modifier.weight(1f)) {
                onSelectMode(TransportMode.BIKE)
            }
            ToggleChip(strings.routeOptionsLabel, showRouteOptions) { showRouteOptions = !showRouteOptions }
        }

        if (showRouteOptions) {
            Spacer(Modifier.height(8.dp))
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
        }

        Spacer(Modifier.height(12.dp))

        when (val loadState = state.routePreview.loadState) {
            is RoutePreviewLoadState.Loading -> {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = accentBlue)
                }
            }
            is RoutePreviewLoadState.Error -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(OdaqColors.TrafficRed.copy(alpha = 0.12f))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = loadState.message,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.language == AppLanguage.TURKISH) "Tekrar Dene" else "Retry")
                    }
                }
            }
            is RoutePreviewLoadState.Success -> {
                loadState.routes.forEachIndexed { idx, route ->
                    RouteOptionCard(
                        route = route,
                        selected = idx == loadState.selectedIndex,
                        language = state.language,
                        distanceUnit = state.distanceUnit,
                        onClick = { onSelectRoute(idx) }
                    )
                    Spacer(Modifier.height(8.dp))
                }

                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = onStartNavigation,
                    enabled = state.canStartPreviewNavigation,
                    colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Icon(Icons.Rounded.Navigation, null)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.startNavigation, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }
            RoutePreviewLoadState.Idle -> Unit
        }
    }
}

@Composable
private fun RouteOptionCard(
    route: NavigationRoute,
    selected: Boolean,
    language: AppLanguage,
    distanceUnit: DistanceUnit,
    onClick: () -> Unit
) {
    val strings = OdaqStrings.of(language)
    val borderColor = if (selected) OdaqColors.OdaqBlue else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) OdaqColors.OdaqBlue.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .border(1.25.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    GeoMath.formatDuration(route.durationSeconds, language),
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        route.trafficDelaySeconds >= 420 -> OdaqColors.TrafficRed
                        route.trafficDelaySeconds >= 120 -> OdaqColors.TrafficOrange
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    GeoMath.formatDistance(route.distanceMeters, language, distanceUnit),
                    fontSize = 13.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (route.trafficDelaySeconds >= 60) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "+${route.trafficDelaySeconds / 60} dk",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = OdaqColors.TrafficOrange
                    )
                }
                if (route.hasToll) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        strings.tollRoad,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
            if (route.summary.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    route.summary,
                    fontSize = 12.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                GeoMath.formatEta(route.durationSeconds),
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                strings.arrivalLabel,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Google Maps-style Top Header for Route Preview on phones:
 * Keeps Origin/Destination + single-line Drive/Walk/Bike + Tune icon at top, leaving the middle
 * of the screen completely open for the interactive full-route map!
 */
@Composable
fun RoutePreviewTopCard(
    state: OdaqUiState,
    isDark: Boolean,
    onEditOrigin: () -> Unit,
    onClearOrigin: () -> Unit,
    onSwapOriginDest: () -> Unit,
    onEditDestination: () -> Unit,
    onSelectMode: (TransportMode) -> Unit,
    onToggleTolls: (Boolean) -> Unit,
    onToggleHighways: (Boolean) -> Unit,
    onToggleFerries: (Boolean) -> Unit,
    onSaveRoute: () -> Unit,
    onMoveStop: (Int, Int) -> Unit,
    onRemoveStop: (Int) -> Unit,
    onBack: () -> Unit
) {
    val strings = OdaqStrings.of(state.language)
    val accentBlue = if (isDark) OdaqColors.OdaqBlueLight else OdaqColors.OdaqBlue
    var showRouteOptions by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditOrigin() }
                ) {
                    Icon(Icons.Rounded.MyLocation, null, tint = accentBlue, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = state.customOrigin?.name ?: strings.originYourLocation,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (state.customOrigin != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.customOrigin != null) {
                        IconButton(onClick = onClearOrigin, modifier = Modifier.size(20.dp)) {
                            Icon(Icons.Rounded.Close, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        }
                    }
                }
                state.intermediateStops.forEachIndexed { idx, stop ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${idx + 1}.", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accentBlue)
                        Spacer(Modifier.width(6.dp))
                        Text(stop.name, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onRemoveStop(idx) }, modifier = Modifier.size(22.dp)) {
                            Icon(Icons.Rounded.Close, null, tint = OdaqColors.TrafficRed, modifier = Modifier.size(14.dp))
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditDestination() }
                ) {
                    Icon(Icons.Rounded.Place, null, tint = OdaqColors.TrafficRed, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = state.selectedPlace?.name ?: strings.directions,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = onSwapOriginDest, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.SwapVert, contentDescription = strings.swapRoute, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onSaveRoute, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.BookmarkBorder, contentDescription = strings.saveRoute, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Single-line 4-Mode Tabs (Drive / Bus / Walk / Bike) + Compact Tune Icon
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            ModeChip(Icons.Rounded.DirectionsCar, strings.drive, state.routeOptions.mode == TransportMode.DRIVE, Modifier.weight(1f)) {
                onSelectMode(TransportMode.DRIVE)
            }
            ModeChip(Icons.Rounded.DirectionsBus, strings.transit, state.routeOptions.mode == TransportMode.TRANSIT, Modifier.weight(1f)) {
                onSelectMode(TransportMode.TRANSIT)
            }
            ModeChip(Icons.AutoMirrored.Rounded.DirectionsWalk, strings.walk, state.routeOptions.mode == TransportMode.WALK, Modifier.weight(1f)) {
                onSelectMode(TransportMode.WALK)
            }
            ModeChip(Icons.AutoMirrored.Rounded.DirectionsBike, strings.bike, state.routeOptions.mode == TransportMode.BIKE, Modifier.weight(1f)) {
                onSelectMode(TransportMode.BIKE)
            }
            val hasAvoids = state.routeOptions.avoidTolls || state.routeOptions.avoidHighways || state.routeOptions.avoidFerries
            IconButton(
                onClick = { showRouteOptions = !showRouteOptions },
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (showRouteOptions || hasAvoids) OdaqColors.OdaqBlue.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Icon(
                    Icons.Rounded.Tune,
                    contentDescription = strings.routeOptionsLabel,
                    tint = if (showRouteOptions || hasAvoids) accentBlue else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (showRouteOptions) {
            Spacer(Modifier.height(8.dp))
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
        }
    }
}

/**
 * Google Maps-style Compact Bottom Bar for Route Preview on phones:
 * Shows selected route duration/distance/ETA, Transit line badges & stops for Bus/Metro, sleek alternatives, and Cobalt Start button.
 */
@Composable
fun RoutePreviewBottomCard(
    state: OdaqUiState,
    isDark: Boolean,
    onSelectRoute: (Int) -> Unit,
    onStartNavigation: () -> Unit,
    onRetry: () -> Unit = {}
) {
    val strings = OdaqStrings.of(state.language)
    val accentBlue = if (isDark) OdaqColors.OdaqBlueLight else OdaqColors.OdaqBlue

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (val loadState = state.routePreview.loadState) {
            is RoutePreviewLoadState.Loading -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                ) {
                    CircularProgressIndicator(color = accentBlue, modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(strings.recalculating, fontSize = 13.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            is RoutePreviewLoadState.Error -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(OdaqColors.TrafficRed.copy(alpha = 0.12f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = loadState.message,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.language == AppLanguage.TURKISH) "Tekrar Dene" else "Retry", fontWeight = FontWeight.Bold)
                    }
                }
            }
            is RoutePreviewLoadState.Success -> {
                val selectedRoute = loadState.routes.getOrNull(loadState.selectedIndex)
                if (selectedRoute != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = GeoMath.formatDuration(selectedRoute.durationSeconds, state.language),
                                    fontSize = 23.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        selectedRoute.trafficDelaySeconds >= 420 -> OdaqColors.TrafficRed
                                        selectedRoute.trafficDelaySeconds >= 120 -> OdaqColors.TrafficOrange
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "(${GeoMath.formatDistance(selectedRoute.distanceMeters, state.language, state.distanceUnit)})",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val sub = buildString {
                                if (selectedRoute.summary.isNotBlank()) append(selectedRoute.summary)
                                if (selectedRoute.summary.isNotBlank()) append(" • ")
                                append("${GeoMath.formatEta(selectedRoute.durationSeconds)} ${strings.arrivalLabel}")
                            }
                            Text(
                                text = sub,
                                fontSize = 12.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Google Maps Public Transit Leg Badges & Stop Breakdown (Bus / Metro / Tram)
                    if (selectedRoute.transitLegs.isNotEmpty()) {
                        TransitLegBadgeChain(legs = selectedRoute.transitLegs)
                        TransitLegStepsSummary(
                            legs = selectedRoute.transitLegs,
                            language = state.language
                        )
                    }

                    if (loadState.routes.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            loadState.routes.forEachIndexed { idx, r ->
                                val isSel = idx == loadState.selectedIndex
                                val chipLabel = if (r.transitLegs.isNotEmpty()) {
                                    val lines = r.transitLegs.filter { it.mode != "WALK" }.joinToString(" › ") { it.lineName.ifBlank { it.mode } }
                                    "${GeoMath.formatDuration(r.durationSeconds, state.language)} • $lines"
                                } else {
                                    "${GeoMath.formatDuration(r.durationSeconds, state.language)} • ${GeoMath.formatDistance(r.distanceMeters, state.language, state.distanceUnit)}"
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isSel) OdaqColors.OdaqBlue.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                        .border(1.dp, if (isSel) OdaqColors.OdaqBlue else Color.Transparent, RoundedCornerShape(12.dp))
                                        .clickable { onSelectRoute(idx) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = chipLabel,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSel) accentBlue else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = onStartNavigation,
                        enabled = state.canStartPreviewNavigation,
                        colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Rounded.Navigation, null, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(strings.startNow, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                    }
                }
            }
            RoutePreviewLoadState.Idle -> Unit
        }
    }
}

/**
 * F08 / F09: Component-verified Offline Maps Panel.
 * Shows distinct Tiles/Search/Routing verification status, Cancel while downloading, Retry on failure,
 * and clearly distinguishes map-only Türkiye Overview from routable city packs.
 */
@Composable
fun OfflineMapsPanel(
    regions: List<OfflineRegionStatus>,
    isOnline: Boolean,
    language: AppLanguage,
    onDownload: (OfflineRegionSpec, Float) -> Unit,
    onCancelDownload: (String) -> Unit = {},
    onDelete: (OfflineRegionSpec) -> Unit,
    onBack: () -> Unit
) {
    val strings = OdaqStrings.of(language)
    val tr = language == AppLanguage.TURKISH
    val density = LocalDensity.current.density
    val totalMb = regions.sumOf { it.sizeBytes } / (1024.0 * 1024.0)

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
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
            modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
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
                                if (tr) item.spec.nameTr else item.spec.nameEn,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            val detail = if (item.isDownloaded) {
                                val mb = String.format(Locale.US, "%.1f MB", item.sizeBytes / (1024.0 * 1024.0))
                                if (item.spec.supportsOfflineRouting) {
                                    "$mb • ${item.poiCount} POI • ${item.roadNodesCount} ${if (tr) "yol düğümü" else "road nodes"}"
                                } else {
                                    "$mb • ${item.poiCount} POI • ${if (tr) "Sadece genel görünüm (çevrim dışı rota yok)" else "Overview only (no offline routing)"}"
                                }
                            } else {
                                if (item.spec.supportsOfflineRouting) {
                                    "~${item.spec.estimatedMb} MB (${if (tr) "Harita + Arama + Çevrim Dışı Rota" else "Map + Search + Offline Routing"})"
                                } else {
                                    "~${item.spec.estimatedMb} MB (${if (tr) "Genel Harita + Arama — Rota yok" else "Overview Map + Search — No Routing"})"
                                }
                            }
                            Text(detail, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                            if (item.isDownloaded || item.tilesState == OfflineComponentState.FAILED || item.poiState == OfflineComponentState.FAILED || item.graphState == OfflineComponentState.FAILED) {
                                val tileTxt = componentBadge(if (tr) "Karolar" else "Tiles", item.tilesState)
                                val poiTxt = componentBadge(if (tr) "Arama" else "POIs", item.poiState)
                                val routeTxt = if (item.spec.supportsOfflineRouting) {
                                    " • " + componentBadge(if (tr) "Rota Ağı" else "Roads", item.graphState)
                                } else ""
                                Text(
                                    text = "$tileTxt • $poiTxt$routeTxt",
                                    fontSize = 10.5.sp,
                                    color = if (item.isDownloaded) OdaqColors.TrafficGreen else OdaqColors.TrafficOrange,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            if (!item.errorMessage.isNullOrBlank()) {
                                Text(
                                    text = item.errorMessage,
                                    fontSize = 11.sp,
                                    color = OdaqColors.TrafficRed,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        when {
                            item.isDownloading -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${item.progressPercent}%", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    IconButton(onClick = { onCancelDownload(item.spec.id) }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = strings.cancelLabel, tint = OdaqColors.TrafficRed, modifier = Modifier.size(18.dp))
                                    }
                                }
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
                                    Text(
                                        if (!item.errorMessage.isNullOrBlank()) {
                                            if (tr) "Tekrar" else "Retry"
                                        } else strings.download,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                    if (item.isDownloading) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { item.progressPercent / 100f },
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp))
                        )
                    }
                }
            }
        }
    }
}

private fun componentBadge(label: String, state: OfflineComponentState): String = when (state) {
    OfflineComponentState.VERIFIED -> "$label ✓"
    OfflineComponentState.DOWNLOADING -> "$label …"
    OfflineComponentState.FAILED -> "$label ✕"
    OfflineComponentState.NOT_APPLICABLE -> "$label –"
    OfflineComponentState.NOT_INSTALLED -> "$label ○"
}

/**
 * F12 / F13 / F14: Saved Places, Shortcuts (Home/Work/Parked Car with GPS vs Manual badge),
 * Favorite Routes (mode/stops/avoidances preserved), Rename & Delete actions.
 */
@Composable
fun SavedHubPanel(
    savedPlaces: List<SavedPlaceEntity>,
    favoriteRoutes: List<FavoriteRouteEntity>,
    tripStats: List<TripStatEntity>,
    language: AppLanguage,
    distanceUnit: DistanceUnit,
    onSelectSavedPlace: (SavedPlaceEntity) -> Unit,
    onRenameSavedPlace: (id: String, type: String, newName: String) -> Unit = { _, _, _ -> },
    onDeleteSavedPlace: (id: String, type: String) -> Unit = { _, _ -> },
    onOpenFavoriteRoute: (FavoriteRouteEntity) -> Unit,
    onRenameFavoriteRoute: (id: Long, newTitle: String) -> Unit = { _, _ -> },
    onDeleteFavoriteRoute: (Long) -> Unit,
    onSaveParkedCar: () -> Unit,
    onBack: () -> Unit
) {
    val strings = OdaqStrings.of(language)
    val tr = language == AppLanguage.TURKISH
    var editingPlace by remember { mutableStateOf<SavedPlaceEntity?>(null) }
    var editingRoute by remember { mutableStateOf<FavoriteRouteEntity?>(null) }
    var editDraft by remember { mutableStateOf("") }

    if (editingPlace != null) {
        val target = editingPlace!!
        AlertDialog(
            onDismissRequest = { editingPlace = null },
            title = { Text(if (tr) "Yer Adını Düzenle" else "Rename Place") },
            text = {
                OutlinedTextField(
                    value = editDraft,
                    onValueChange = { editDraft = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (editDraft.isNotBlank()) onRenameSavedPlace(target.id, target.type, editDraft)
                    editingPlace = null
                }) { Text(strings.saveLabel) }
            },
            dismissButton = {
                TextButton(onClick = { editingPlace = null }) { Text(strings.cancelLabel) }
            }
        )
    }

    if (editingRoute != null) {
        val target = editingRoute!!
        AlertDialog(
            onDismissRequest = { editingRoute = null },
            title = { Text(if (tr) "Rota Adını Düzenle" else "Rename Route") },
            text = {
                OutlinedTextField(
                    value = editDraft,
                    onValueChange = { editDraft = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (editDraft.isNotBlank()) onRenameFavoriteRoute(target.id, editDraft)
                    editingRoute = null
                }) { Text(strings.saveLabel) }
            },
            dismissButton = {
                TextButton(onClick = { editingRoute = null }) { Text(strings.cancelLabel) }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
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

        Spacer(Modifier.height(14.dp))
        SectionHeader(strings.favorites)
        Spacer(Modifier.height(6.dp))

        if (savedPlaces.isEmpty()) {
            Text(strings.noResults, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            savedPlaces.forEach { sp ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectSavedPlace(sp) }
                        .padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = when (sp.type) {
                            "HOME" -> Icons.Rounded.Home
                            "WORK" -> Icons.Rounded.Work
                            "PARKED_CAR" -> Icons.Rounded.LocalParking
                            else -> Icons.Rounded.Bookmark
                        },
                        contentDescription = sp.type,
                        tint = OdaqColors.OdaqBlue,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(sp.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            val typeTag = when (sp.type) {
                                "HOME" -> strings.home
                                "WORK" -> strings.work
                                "PARKED_CAR" -> when (sp.source) {
                                    "AUTO_GPS" -> if (tr) "GPS" else "GPS"
                                    "MANUAL" -> if (tr) "Elle" else "Manual"
                                    else -> strings.parkedCar
                                }
                                else -> null
                            }
                            if (typeTag != null) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = typeTag,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = OdaqColors.OdaqBlue,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(OdaqColors.OdaqBlue.copy(alpha = 0.14f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Text(sp.address, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(
                        onClick = {
                            editDraft = sp.name
                            editingPlace = sp
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = if (tr) "Düzenle" else "Edit", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    }
                    IconButton(
                        onClick = { onDeleteSavedPlace(sp.id, sp.type) },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = strings.delete, tint = OdaqColors.TrafficRed, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        if (favoriteRoutes.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            SectionHeader(if (tr) "Favori Rotalar" else "Favorite Routes")
            favoriteRoutes.forEach { fr ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenFavoriteRoute(fr) }
                        .padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Directions, null, tint = OdaqColors.OdaqBlue, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(fr.title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val modeLabel = when (fr.mode) {
                            TransportMode.TRANSIT.name -> strings.transit
                            TransportMode.WALK.name -> strings.walk
                            TransportMode.BIKE.name -> strings.bike
                            else -> strings.drive
                        }
                        val avoidSummary = buildList {
                            if (fr.avoidTolls) add(strings.avoidTolls)
                            if (fr.avoidHighways) add(strings.avoidHighways)
                            if (fr.avoidFerries) add(strings.avoidFerries)
                        }.joinToString(" • ")
                        Text(
                            text = if (avoidSummary.isNotBlank()) "$modeLabel • $avoidSummary" else modeLabel,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = {
                            editDraft = fr.title
                            editingRoute = fr
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = if (tr) "Düzenle" else "Edit", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = { onDeleteFavoriteRoute(fr.id) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Delete, contentDescription = strings.delete, tint = OdaqColors.TrafficRed, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionHeader(strings.tripStats)
        Spacer(Modifier.height(6.dp))
        if (tripStats.isEmpty()) {
            Text(
                if (tr) "Henüz tamamlanan yolculuk yok." else "No completed trips yet.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val totalMeters = tripStats.sumOf { it.distanceMeters }
            val totalMin = tripStats.sumOf { it.durationSeconds } / 60
            Text(
                "${GeoMath.formatDistance(totalMeters, language, distanceUnit)} • $totalMin dk (${tripStats.size})",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            tripStats.take(5).forEach { stat ->
                val maxSpd = GeoMath.formatSpeedValue(stat.maxSpeedKmh.toInt(), distanceUnit)
                val spdUnit = GeoMath.speedUnitLabel(language, distanceUnit)
                Text(
                    "${stat.destinationName} — ${GeoMath.formatDistance(stat.distanceMeters, language, distanceUnit)}, max $maxSpd $spdUnit",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
        }
    }
}

/**
 * Clean, categorized consumer Settings panel (zero API keys, zero server URLs, zero developer/admin settings).
 * - F11: Separate Traffic Overlay vs Traffic-Aware Routing toggles.
 * - F15: Separate "Clear History" vs "Full Reset" with explicit confirmation dialogs.
 * - F16: Visible & functional Location History (default OFF) and Battery Saver switches.
 * - F21: Honest TTS voice pack missing notice + install link.
 * - F22: Rich update card (version, size, TR/EN release notes, single-flight button, indeterminate/percent progress, cancel).
 * - F23: Transparent Privacy & Data section + opt-in Anonymous Usage Metrics toggle + Reset Device ID.
 */
@Composable
fun SettingsPanel(
    state: OdaqUiState,
    onLanguageChange: (AppLanguage) -> Unit,
    onThemeChange: (MapThemeMode) -> Unit,
    onLayerChange: (MapLayerType) -> Unit,
    onDistanceUnitChange: (DistanceUnit) -> Unit,
    onTrafficToggle: (Boolean) -> Unit,
    onTrafficRoutingToggle: (Boolean) -> Unit = {},
    onVoiceToggle: (Boolean) -> Unit,
    onInstallTtsData: () -> Unit = {},
    onSpeedAlertToggle: (Boolean) -> Unit,
    onBatterySaverToggle: (Boolean) -> Unit,
    onHistoryToggle: (Boolean) -> Unit,
    onAnonymousTelemetryToggle: (Boolean) -> Unit = {},
    onResetDeviceId: () -> Unit = {},
    onOpenOffline: () -> Unit,
    onOpenSavedHub: () -> Unit,
    onCheckUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
    onCancelUpdate: () -> Unit = {},
    onClearHistory: (alsoDisableHistory: Boolean) -> Unit = {},
    onFullReset: () -> Unit = {},
    onClearData: () -> Unit,
    onBack: () -> Unit
) {
    val strings = OdaqStrings.of(state.language)
    val tr = state.language == AppLanguage.TURKISH
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var alsoDisableHistoryChecked by remember { mutableStateOf(false) }
    var showFullResetDialog by remember { mutableStateOf(false) }
    var showPrivacyDetailsDialog by remember { mutableStateOf(false) }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text(if (tr) "Geçmişi Temizle" else "Clear History") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (tr)
                            "Son aramalar, yerel konum geçmişi ve yolculuk istatistikleri silinecek. Kayıtlı yerler (Ev/İş/Park/Favoriler), favori rotalar ve çevrim dışı haritalar korunur."
                        else
                            "Recent searches, local location history, and trip statistics will be deleted. Saved places (Home/Work/Parked/Favorites), favorite routes, and offline maps are kept.",
                        fontSize = 13.sp
                    )
                    if (state.locationHistoryEnabled) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { alsoDisableHistoryChecked = !alsoDisableHistoryChecked }
                        ) {
                            Checkbox(
                                checked = alsoDisableHistoryChecked,
                                onCheckedChange = { alsoDisableHistoryChecked = it }
                            )
                            Text(
                                if (tr) "Gelecekteki yerel konum kaydını da kapat" else "Also disable future local location history",
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onClearHistory(alsoDisableHistoryChecked)
                    showClearHistoryDialog = false
                }) {
                    Text(if (tr) "Geçmişi Sil" else "Clear History", color = OdaqColors.TrafficRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) { Text(strings.cancelLabel) }
            }
        )
    }

    if (showFullResetDialog) {
        AlertDialog(
            onDismissRequest = { showFullResetDialog = false },
            title = { Text(if (tr) "Uygulamayı Tamamen Sıfırla" else "Full App Reset") },
            text = {
                Text(
                    if (tr)
                        "Bu işlem geri alınamaz. Kayıtlı tüm yerler (Ev/İş/Park/Favoriler), favori rotalar, geçmiş, indirilen tüm çevrim dışı haritalar, önbellekler, tercihler ve anonim cihaz kimliği tamamen silinecektir."
                    else
                        "This action cannot be undone. All saved places (Home/Work/Parked/Favorites), favorite routes, history, downloaded offline maps, caches, preferences, and anonymous device ID will be permanently deleted.",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onFullReset()
                    showFullResetDialog = false
                }) {
                    Text(if (tr) "Tamamen Sıfırla" else "Full Reset", color = OdaqColors.TrafficRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showFullResetDialog = false }) { Text(strings.cancelLabel) }
            }
        )
    }

    if (showPrivacyDetailsDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDetailsDialog = false },
            title = { Text(strings.privacyTitle) },
            text = {
                Text(
                    if (tr)
                        "• Yerel Saklama: Kayıtlı yerler, favori rotalar, arama geçmişi ve isteğe bağlı konum geçmişi (varsayılan KAPALI) cihazdaki yerel SQLite veritabanında tutulur ve bulut yedeklemeye dahil edilmez.\n\n" +
                            "• Çevrim İçi İstekler: Çevrim içi arama, harita ve rota hesaplama sırasında yalnızca aktif sorgu/koordinat bilgileri OpenFreeMap, EOxCloudless, Valhalla FOSSGIS, Overture CDN, ArcGIS, Photon, Nominatim, Overpass, Wikipedia ve ODAQ Proxy (TomTom Orbis / Google Places) servislerine iletilir.\n\n" +
                            "• Anonim Cihaz Sayımı: Varsayılan KAPALI olan bu seçenek yalnızca açıldığında rastgele bir cihaz kimliğiyle günlük/aylık aktif cihaz sayımına katılır; sunucuda kişisel konum geçmişi tutulmaz."
                    else
                        "• Local Storage: Saved places, favorite routes, recent searches, and opt-in location history (OFF by default) are stored locally in device SQLite and excluded from cloud backups.\n\n" +
                            "• Online Requests: Online map, search, and routing send only active query/route coordinates to OpenFreeMap, EOxCloudless, Valhalla FOSSGIS, Overture CDN, ArcGIS, Photon, Nominatim, Overpass, Wikipedia, and ODAQ Proxy (TomTom Orbis / Google Places).\n\n" +
                            "• Anonymous Usage Metrics: OFF by default; only when enabled does the app send a random device ID for aggregate active-device counts. Personal location history is never stored on our server.",
                    fontSize = 12.5.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDetailsDialog = false }) {
                    Text(if (tr) "Tamam" else "OK")
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Spacer(Modifier.width(6.dp))
            Text(strings.settings, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
            Text(
                "v${BuildConfig.VERSION_NAME}",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(OdaqColors.OdaqBlue.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }

        // 1. Appearance & Theme
        SectionHeader(strings.sectionAppearance)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            ToggleChip(strings.themeAuto, state.themeMode == MapThemeMode.AUTO, Modifier.weight(1f)) { onThemeChange(MapThemeMode.AUTO) }
            ToggleChip(strings.themeLight, state.themeMode == MapThemeMode.LIGHT, Modifier.weight(1f)) { onThemeChange(MapThemeMode.LIGHT) }
            ToggleChip(strings.themeDark, state.themeMode == MapThemeMode.DARK, Modifier.weight(1f)) { onThemeChange(MapThemeMode.DARK) }
            ToggleChip(strings.themeAmoled, state.themeMode == MapThemeMode.AMOLED, Modifier.weight(1f)) { onThemeChange(MapThemeMode.AMOLED) }
        }

        // 2. Navigation, Traffic & Power (F11, F16, F21)
        SectionHeader(strings.sectionNavTraffic)
        SettingSwitchRow(strings.voiceGuidance, state.voiceEnabled, onVoiceToggle)
        if (state.voiceEnabled && (state.ttsLanguageStatus == TtsLanguageStatus.MISSING_DATA || state.ttsLanguageStatus == TtsLanguageStatus.NOT_SUPPORTED)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(OdaqColors.TrafficOrange.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = if (tr) "Cihazda Türkçe ses paketi eksik." else "Voice language pack missing on this device.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onInstallTtsData) {
                    Text(if (tr) "Yükle" else "Install", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        SettingSwitchRow(strings.speedAlerts, state.speedAlertsEnabled, onSpeedAlertToggle)
        SettingSwitchRow(
            if (tr) "Haritada Trafik Renkleri" else "Show Traffic on Map",
            state.trafficOverlayEnabled,
            onTrafficToggle
        )
        SettingSwitchRow(
            if (tr) "Rotada Canlı Trafik Kullan" else "Use Live Traffic in Routing",
            state.trafficRoutingEnabled,
            onTrafficRoutingToggle
        )
        SettingSwitchRow(strings.batterySaver, state.batterySaverEnabled, onBatterySaverToggle)

        // 3. Distance Units & Language
        SectionHeader(strings.unitsLabel)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ToggleChip(strings.unitKm, state.distanceUnit == DistanceUnit.KM, Modifier.weight(1f)) { onDistanceUnitChange(DistanceUnit.KM) }
            ToggleChip(strings.unitMiles, state.distanceUnit == DistanceUnit.MILES, Modifier.weight(1f)) { onDistanceUnitChange(DistanceUnit.MILES) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ToggleChip("Türkçe", state.language == AppLanguage.TURKISH, Modifier.weight(1f)) { onLanguageChange(AppLanguage.TURKISH) }
            ToggleChip("English", state.language == AppLanguage.ENGLISH, Modifier.weight(1f)) { onLanguageChange(AppLanguage.ENGLISH) }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

        // 4. Data & Privacy (F15, F16, F23)
        SectionHeader(strings.sectionDataPrivacy)
        SettingSwitchRow(strings.locationHistory, state.locationHistoryEnabled, onHistoryToggle)
        SettingSwitchRow(
            if (tr) "Anonim Kullanım Sayımı (İsteğe Bağlı)" else "Anonymous Usage Metrics (Opt-in)",
            state.anonymousTelemetryEnabled,
            onAnonymousTelemetryToggle
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { showPrivacyDetailsDialog = true },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.PrivacyTip, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (tr) "Veri Akışı" else "Data Policy", fontSize = 12.5.sp)
            }
            OutlinedButton(
                onClick = onResetDeviceId,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(if (tr) "Kimliği Yenile" else "Rotate ID", fontSize = 12.5.sp)
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

        // 5. Updates (F22)
        SectionHeader(strings.sectionApp)
        OutlinedButton(
            onClick = onCheckUpdates,
            enabled = !state.isUpdateDownloading,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.SystemUpdate, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(strings.checkUpdates, fontSize = 13.5.sp)
        }
        state.updateStatusMessage?.let { msg ->
            Text(msg, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.availableUpdate?.let { upd ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val sizeInfo = upd.sizeLabel.ifBlank {
                    if (upd.sizeBytes > 0L) String.format(Locale.US, "%.1f MB", upd.sizeBytes / (1024.0 * 1024.0)) else ""
                }
                Text(
                    text = if (sizeInfo.isNotBlank()) "v${upd.versionName} • $sizeInfo" else "v${upd.versionName}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                val notes = if (tr) upd.releaseNotesTr else upd.releaseNotesEn
                if (notes.isNotBlank()) {
                    Text(notes, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onInstallUpdate,
                        enabled = !state.isUpdateDownloading,
                        colors = ButtonDefaults.buttonColors(containerColor = OdaqColors.OdaqBlue, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (state.isUpdateDownloading) {
                                if (tr) "İndiriliyor…" else "Downloading…"
                            } else {
                                if (tr) "v${upd.versionName} İndir ve Kur" else "Download & Install v${upd.versionName}"
                            },
                            fontSize = 13.sp
                        )
                    }
                    if (state.isUpdateDownloading) {
                        OutlinedButton(
                            onClick = onCancelUpdate,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(strings.cancelLabel, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
        state.updateDownloadProgress?.let { prog ->
            if (prog.percent != null) {
                LinearProgressIndicator(
                    progress = { prog.percent / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("${prog.percent}%", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                // F22: Indeterminate bar when Content-Length is unknown — never fake 100%!
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                val mbRead = String.format(Locale.US, "%.1f MB", prog.bytesRead / (1024.0 * 1024.0))
                Text(
                    if (tr) "İndirilen: $mbRead" else "Downloaded: $mbRead",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

        // 6. Distinct History Clear vs Full Reset (F15)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = {
                    alsoDisableHistoryChecked = false
                    showClearHistoryDialog = true
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(strings.clearAllData, fontSize = 12.5.sp)
            }
            TextButton(
                onClick = { showFullResetDialog = true },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Delete, null, tint = OdaqColors.TrafficRed, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    if (tr) "Tam Sıfırlama" else "Full Reset",
                    color = OdaqColors.TrafficRed,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * Google Maps-style Profile/Menu Sheet opened from the circular button inside the search bar.
 */
@Composable
fun OdaqMenuSheet(
    state: OdaqUiState,
    isDark: Boolean,
    onOpenOffline: () -> Unit,
    onOpenSavedHub: () -> Unit,
    onOpenSettings: () -> Unit,
    onCheckUpdates: () -> Unit,
    onClose: () -> Unit
) {
    val strings = OdaqStrings.of(state.language)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            OdaqBrandMark(size = 24.dp, isDark = isDark)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("ODAQ MAPS", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text("v${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurface)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
        SettingsLinkRow(Icons.Rounded.CloudDownload, strings.offlineMaps, onOpenOffline)
        SettingsLinkRow(Icons.Rounded.Bookmark, strings.savedTab, onOpenSavedHub)
        SettingsLinkRow(Icons.Rounded.Settings, strings.settings, onOpenSettings)
        SettingsLinkRow(Icons.Rounded.SystemUpdate, strings.checkUpdates, onCheckUpdates)
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title.uppercase(Locale.getDefault()),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun SettingsLinkRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SettingSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.5.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = OdaqColors.OdaqBlue)
        )
    }
}

@Composable
fun PlaceRowItem(
    place: PlaceResult,
    language: AppLanguage,
    distanceUnit: DistanceUnit,
    accentBlue: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(accentBlue.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Place, null, tint = accentBlue, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = place.name,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (place.address.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = place.address,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (place.category.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = place.category,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accentBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        place.distanceMeters?.let { dist ->
            Spacer(Modifier.width(8.dp))
            Text(
                GeoMath.formatDistance(dist, language, distanceUnit),
                fontSize = 12.sp,
                color = accentBlue,
                fontWeight = FontWeight.Bold
            )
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
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
            .padding(vertical = 10.dp, horizontal = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(3.dp))
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TransitLegBadgeChain(legs: List<TransitLeg>) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        legs.forEachIndexed { idx, leg ->
            if (idx > 0) {
                Text("›", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (leg.mode == "WALK") {
                val mins = (leg.durationSeconds / 60.0).toInt().coerceAtLeast(1)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.DirectionsWalk,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = "$mins",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val badgeBg = when (leg.mode) {
                    "SUBWAY" -> Color(0xFFD93025) // Metro red
                    "TRAM" -> Color(0xFF0F9D58)   // Tram green
                    "RAIL", "REGIONAL_RAIL", "SUBURBAN" -> Color(0xFF7C3AED)
                    "FERRY" -> Color(0xFF0284C7)
                    else -> OdaqColors.OdaqBlue   // Bus cobalt blue
                }
                val modeIcon = when (leg.mode) {
                    "SUBWAY" -> Icons.Rounded.Subway
                    "TRAM" -> Icons.Rounded.Tram
                    "RAIL", "REGIONAL_RAIL", "SUBURBAN" -> Icons.Rounded.Train
                    "FERRY" -> Icons.Rounded.DirectionsBoat
                    else -> Icons.Rounded.DirectionsBus
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(badgeBg)
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                ) {
                    Icon(modeIcon, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                    if (leg.lineName.isNotBlank()) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = leg.lineName,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransitLegStepsSummary(
    legs: List<TransitLeg>,
    language: AppLanguage
) {
    val tr = language == AppLanguage.TURKISH
    val ridingLegs = legs.filter { it.mode != "WALK" }
    if (ridingLegs.isEmpty()) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ridingLegs.take(3).forEach { leg ->
            val modeLabel = when (leg.mode) {
                "SUBWAY" -> if (tr) "Metro" else "Metro"
                "TRAM" -> if (tr) "Tramvay" else "Tram"
                "RAIL", "REGIONAL_RAIL", "SUBURBAN" -> if (tr) "Banliyö" else "Rail"
                "FERRY" -> if (tr) "Vapur" else "Ferry"
                else -> if (tr) "Otobüs" else "Bus"
            }
            val timeInfo = if (leg.departureTimeLabel.isNotBlank() && leg.arrivalTimeLabel.isNotBlank()) {
                "${leg.departureTimeLabel}–${leg.arrivalTimeLabel}"
            } else {
                GeoMath.formatDuration(leg.durationSeconds, language)
            }
            val stopLabel = if (leg.stopCount > 0) {
                " • ${leg.stopCount} ${if (tr) "durak" else "stops"}"
            } else ""
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = leg.lineName.ifBlank { modeLabel },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (leg.mode == "SUBWAY") OdaqColors.TrafficRed else OdaqColors.OdaqBlue,
                    modifier = Modifier.width(52.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${leg.fromName} → ${leg.toName}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$timeInfo$stopLabel${if (leg.headsign.isNotBlank()) " • ${leg.headsign}" else ""}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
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
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

fun categoryIconFor(cat: PoiCategory): ImageVector = when (cat) {
    PoiCategory.RESTAURANT -> Icons.Rounded.Restaurant
    PoiCategory.CAFE -> Icons.Rounded.LocalCafe
    PoiCategory.FUEL -> Icons.Rounded.LocalGasStation
    PoiCategory.PHARMACY -> Icons.Rounded.LocalPharmacy
    PoiCategory.SUPERMARKET -> Icons.Rounded.LocalGroceryStore
    PoiCategory.HOSPITAL -> Icons.Rounded.LocalHospital
    PoiCategory.HOTEL -> Icons.Rounded.Hotel
    PoiCategory.PARKING -> Icons.Rounded.LocalParking
    PoiCategory.MALL -> Icons.Rounded.LocalMall
}
