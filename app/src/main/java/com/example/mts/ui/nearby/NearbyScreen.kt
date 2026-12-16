package com.example.mts.ui.nearby

import android.Manifest
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.mts.R
import com.example.mts.data.LatLng
import com.example.mts.data.LocationProblem
import com.example.mts.data.Place
import com.example.mts.data.PlaceKind
import com.example.mts.data.currentPosition
import com.example.mts.data.hasLocationPermission
import com.example.mts.ui.common.BackBar
import com.example.mts.ui.common.BaseVm
import com.example.mts.ui.common.ChipRow
import com.example.mts.ui.common.EmptyState
import com.example.mts.ui.common.LoadingState
import com.example.mts.ui.common.OnResume
import com.example.mts.ui.common.Pill
import com.example.mts.ui.common.SelectChip
import com.example.mts.ui.common.SoftCard
import com.example.mts.ui.theme.Leaf
import com.example.mts.ui.theme.LeafSoft
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

sealed interface NearbyState {
    data object NeedsPermission : NearbyState
    data object Locating : NearbyState
    data class LocationFailed(val problem: LocationProblem) : NearbyState
    data class Searching(val here: LatLng) : NearbyState
    data class SearchFailed(val here: LatLng) : NearbyState
    data class Ready(val here: LatLng, val places: List<Place>) : NearbyState
}

class NearbyVm(app: Application, handle: SavedStateHandle) : BaseVm(app) {
    /** The recipe that sent the user here, to point out places named after it. */
    val dish: String? = handle.get<String>("dish")?.takeIf { it.isNotBlank() }
    val kind = MutableStateFlow(if (handle.get<String>("mode") == "shop") PlaceKind.SHOP else PlaceKind.FOOD)
    val state = MutableStateFlow<NearbyState>(NearbyState.NeedsPermission)
    private val places = pantryApp.places
    private var here: LatLng? = null
    private var search: Job? = null

    /** Called once a location permission is held: finds the phone, then the places around it. */
    fun locate() {
        search?.cancel()
        search = viewModelScope.launch {
            state.value = NearbyState.Locating
            val result = currentPosition(pantryApp)
            val position = result.position
            if (position == null) {
                state.value = NearbyState.LocationFailed(result.problem ?: LocationProblem.UNAVAILABLE)
                return@launch
            }
            here = position
            find(position)
        }
    }

    fun choose(newKind: PlaceKind) {
        if (newKind == kind.value) return
        kind.value = newKind
        here?.let { position ->
            search?.cancel()
            search = viewModelScope.launch { find(position) }
        }
    }

    fun retry() {
        val position = here ?: return locate()
        search?.cancel()
        search = viewModelScope.launch { find(position) }
    }

    private suspend fun find(position: LatLng) {
        state.value = NearbyState.Searching(position)
        state.value = try {
            NearbyState.Ready(position, places.nearby(kind.value, position, dish.takeIf { kind.value == PlaceKind.FOOD }))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NearbyState.SearchFailed(position)
        }
    }
}

/** "350 m" up to a kilometre, then "1.2 km" in the app's number format. */
internal fun formatDistance(meters: Double, locale: Locale = Locale.getDefault()): String =
    if (meters < 1_000) "${(Math.round(meters / 10) * 10).coerceAtLeast(10)} m"
    else String.format(locale, "%.1f km", meters / 1_000)

@Composable
private fun categoryLabel(category: String): String = stringResource(
    when (category) {
        "restaurant" -> R.string.place_restaurant
        "fast_food" -> R.string.place_fast_food
        "cafe" -> R.string.place_cafe
        "food_court" -> R.string.place_food_court
        "supermarket" -> R.string.place_supermarket
        "convenience" -> R.string.place_convenience
        "greengrocer" -> R.string.place_greengrocer
        "butcher" -> R.string.place_butcher
        "marketplace" -> R.string.place_marketplace
        else -> R.string.place_shop
    },
)

/** Restaurants or food shops around the phone, on an OpenStreetMap map and in a list sorted by distance. */
@Composable
fun NearbyScreen(onBack: () -> Unit, vm: NearbyVm = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    val kind by vm.kind.collectAsState()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) vm.locate()
    }
    val permissions = arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)

    LaunchedEffect(Unit) {
        if (vm.state.value == NearbyState.NeedsPermission && !hasLocationPermission(context)) askPermission.launch(permissions)
    }
    // Also covers coming back from the system settings with the permission just granted.
    OnResume {
        if (vm.state.value == NearbyState.NeedsPermission && hasLocationPermission(context)) vm.locate()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            BackBar(stringResource(R.string.nearby_title), onBack) {
                if (state is NearbyState.Ready || state is NearbyState.SearchFailed) {
                    IconButton(onClick = vm::locate) { Icon(Icons.Filled.MyLocation, stringResource(R.string.nearby_refresh)) }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ChipRow {
                SelectChip(stringResource(R.string.nearby_food), kind == PlaceKind.FOOD) { vm.choose(PlaceKind.FOOD); selectedId = null }
                SelectChip(stringResource(R.string.nearby_shop), kind == PlaceKind.SHOP) { vm.choose(PlaceKind.SHOP); selectedId = null }
            }
            if (vm.dish != null && kind == PlaceKind.FOOD) {
                Text(
                    stringResource(R.string.nearby_for_dish, vm.dish),
                    Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))

            when (val current = state) {
                NearbyState.NeedsPermission -> EmptyState(
                    Icons.Filled.LocationOff,
                    stringResource(R.string.nearby_permission_title),
                    stringResource(R.string.nearby_permission_body),
                ) {
                    Button(onClick = { askPermission.launch(permissions) }) { Text(stringResource(R.string.nearby_allow)) }
                    OutlinedButton(onClick = { context.openAppSettings() }) { Text(stringResource(R.string.nearby_open_settings)) }
                }
                NearbyState.Locating -> LoadingState()
                is NearbyState.LocationFailed -> EmptyState(
                    Icons.Filled.LocationOff,
                    stringResource(R.string.nearby_no_location_title),
                    stringResource(
                        if (current.problem == LocationProblem.DISABLED) R.string.nearby_location_disabled
                        else R.string.nearby_location_unavailable,
                    ),
                ) {
                    Button(onClick = vm::locate) { Text(stringResource(R.string.retry)) }
                    if (current.problem == LocationProblem.DISABLED) {
                        OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) {
                            Text(stringResource(R.string.nearby_open_settings))
                        }
                    }
                }
                is NearbyState.Searching -> {
                    PlacesMap(current.here, emptyList(), null) {}
                    // Busy public servers can take most of a minute: say so instead of looking stuck.
                    var slow by remember(current) { mutableStateOf(false) }
                    LaunchedEffect(current) {
                        delay(10_000)
                        slow = true
                    }
                    LoadingState(Modifier.weight(1f), label = if (slow) stringResource(R.string.nearby_slow) else null)
                }
                is NearbyState.SearchFailed -> {
                    PlacesMap(current.here, emptyList(), null) {}
                    EmptyState(
                        Icons.Filled.LocationOff,
                        stringResource(R.string.nearby_failed_title),
                        stringResource(R.string.nearby_failed_body),
                        Modifier.weight(1f),
                    ) { Button(onClick = vm::retry) { Text(stringResource(R.string.retry)) } }
                }
                is NearbyState.Ready -> {
                    PlacesMap(current.here, current.places, selectedId) { selectedId = it }
                    if (current.places.isEmpty()) {
                        EmptyState(
                            if (kind == PlaceKind.FOOD) Icons.Filled.Restaurant else Icons.Filled.Storefront,
                            stringResource(R.string.nearby_empty_title),
                            stringResource(R.string.nearby_empty_body),
                            Modifier.weight(1f),
                        )
                    } else {
                        PlaceList(current.places, selectedId, Modifier.weight(1f)) { selectedId = it }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceList(places: List<Place>, selectedId: String?, modifier: Modifier, onSelect: (String) -> Unit) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    // A marker tapped on the map brings its card into view.
    LaunchedEffect(selectedId) {
        val index = places.indexOfFirst { it.id == selectedId }
        if (index >= 0) listState.animateScrollToItem(index)
    }
    LazyColumn(
        modifier,
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(places, key = { it.id }) { place ->
            val selected = place.id == selectedId
            SoftCard(
                Modifier.fillMaxWidth().clickable { onSelect(place.id) }.testTag("place-${place.id}"),
                color = if (selected) LeafSoft else MaterialTheme.colorScheme.surface,
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            place.name,
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            formatDistance(place.distanceMeters),
                            style = MaterialTheme.typography.labelLarge,
                            color = Leaf,
                        )
                    }
                    val details = listOfNotNull(categoryLabel(place.category), place.cuisine).joinToString(" · ")
                    Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    place.openingHours?.let {
                        Text(
                            stringResource(R.string.nearby_hours, it),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (place.matchesDish) {
                        Pill(stringResource(R.string.nearby_matches_dish), LeafSoft, Leaf)
                    }
                    if (selected) {
                        OutlinedButton(onClick = { context.openDirections(place) }, Modifier.padding(top = 4.dp)) {
                            Icon(Icons.Filled.Directions, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.nearby_directions))
                        }
                    }
                }
            }
        }
    }
}

/** The osmdroid map: the phone as a dot, each place as a pin; tapping a pin selects its card. */
@Composable
private fun PlacesMap(here: LatLng, places: List<Place>, selectedId: String?, onSelect: (String) -> Unit) {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val youColor = MaterialTheme.colorScheme.primary.toArgb()
    val mapView = remember {
        Configuration.getInstance().apply {
            userAgentValue = context.packageName
            osmdroidBasePath = File(context.cacheDir, "osmdroid")
            osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles")
        }
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(15.5)
            controller.setCenter(GeoPoint(here.lat, here.lon))
        }
    }
    var framedFor by remember { mutableStateOf<List<Place>?>(null) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onDetach()
        }
    }

    // osmdroid draws past its own bounds unless clipped, over the chips and the list.
    Box(Modifier.fillMaxWidth().height(260.dp).clipToBounds()) {
        AndroidView({ mapView }, Modifier.fillMaxSize().clipToBounds().testTag("nearby-map")) { map ->
            // Dark mode: OpenStreetMap only draws light tiles, so invert them.
            map.overlayManager.tilesOverlay.setColorFilter(if (dark) darkTiles else null)
            map.overlays.clear()
            places.forEach { place ->
                map.overlays += Marker(map).apply {
                    position = GeoPoint(place.position.lat, place.position.lon)
                    title = place.name
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    alpha = if (selectedId == null || selectedId == place.id) 1f else 0.55f
                    infoWindow = null
                    setOnMarkerClickListener { _, _ -> onSelect(place.id); true }
                }
            }
            map.overlays += Marker(map).apply {
                position = GeoPoint(here.lat, here.lon)
                icon = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(youColor)
                    setStroke(6, android.graphics.Color.WHITE)
                    setSize(44, 44)
                }
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                infoWindow = null
                setOnMarkerClickListener { _, _ -> true }
            }

            val selected = places.firstOrNull { it.id == selectedId }
            when {
                selected != null -> map.controller.animateTo(GeoPoint(selected.position.lat, selected.position.lon))
                // New results: fit the phone and the nearest places on screen, once per result list.
                framedFor !== places && places.isNotEmpty() -> {
                    framedFor = places
                    val points = (places.take(8).map { GeoPoint(it.position.lat, it.position.lon) } + GeoPoint(here.lat, here.lon))
                    map.post {
                        map.zoomToBoundingBox(BoundingBox.fromGeoPoints(points).increaseByScale(1.3f), false)
                        if (map.zoomLevelDouble > 17.0) map.controller.setZoom(17.0)
                    }
                }
            }
            map.invalidate()
        }
        // The OpenStreetMap licence asks for this credit wherever its map is shown.
        Text(
            stringResource(R.string.osm_attribution),
            Modifier
                .align(Alignment.BottomEnd)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Dark map tiles: inverts brightness, then turns the hues back half a circle, so parks stay
 * green and water blue (a plain inversion paints them purple and orange), slightly dimmed.
 */
private val darkTiles: ColorMatrixColorFilter by lazy {
    val invert = ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    // Hue rotation by 180 degrees around the luminance axis (Rec. 601 weights).
    val (lr, lg, lb) = Triple(0.299f, 0.587f, 0.114f)
    val cos = -1f
    val sin = 0f
    val hue = ColorMatrix(
        floatArrayOf(
            lr + cos * (1 - lr) + sin * -lr, lg + cos * -lg + sin * -lg, lb + cos * -lb + sin * (1 - lb), 0f, 0f,
            lr + cos * -lr + sin * 0.143f, lg + cos * (1 - lg) + sin * 0.140f, lb + cos * -lb + sin * -0.283f, 0f, 0f,
            lr + cos * -lr + sin * -(1 - lr), lg + cos * -lg + sin * lg, lb + cos * (1 - lb) + sin * lb, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    val dim = ColorMatrix().apply { setScale(0.85f, 0.85f, 0.85f, 1f) }
    ColorMatrixColorFilter(ColorMatrix().apply { postConcat(invert); postConcat(hue); postConcat(dim) })
}

/** Opens directions in whichever maps app the phone has, through a standard geo: link. */
private fun Context.openDirections(place: Place) {
    val label = Uri.encode(place.name)
    val uri = Uri.parse("geo:${place.position.lat},${place.position.lon}?q=${place.position.lat},${place.position.lon}($label)")
    try {
        startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (e: ActivityNotFoundException) {
        // No maps app: the OpenStreetMap website shows the route in the browser instead.
        val web = "https://www.openstreetmap.org/directions?to=${place.position.lat}%2C${place.position.lon}"
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web))) }
    }
}

private fun Context.openAppSettings() {
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
}
