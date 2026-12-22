package io.github.amitmi1.gpsdrivesim.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.Gravity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.amitmi1.gpsdrivesim.core.GeoPoint
import io.github.amitmi1.gpsdrivesim.ui.theme.SimColors
import io.github.amitmi1.gpsdrivesim.ui.theme.SimTheme
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** Vector map style from OpenFreeMap: free, no API key; MapLibre shows its attribution automatically. */
const val MAP_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

/**
 * MapLibre map showing the route, its start and destination, and the simulated car as an arrow
 * pointing where it drives. [top] and [bottom] are the parts covered by the overlays and the
 * sheet: the camera keeps the route and the car in the space between them.
 * Taps on the map are reported through [onTap].
 */
@Composable
fun RouteMap(
    modifier: Modifier,
    route: List<GeoPoint>?,
    start: GeoPoint?,
    destination: GeoPoint?,
    car: GeoPoint?,
    carBearing: Double,
    followCar: Boolean,
    top: Dp,
    bottom: Dp,
    onTap: (GeoPoint) -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val colors = SimTheme.colors
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val currentOnTap by rememberUpdatedState(onTap)
    val topPx = with(density) { top.roundToPx() }
    val bottomPx = with(density) { bottom.roundToPx() }
    val edgePx = with(density) { EDGE_DP.roundToPx() }
    val pad by rememberUpdatedState(Padding(edgePx, topPx + edgePx, edgePx, bottomPx + edgePx))
    // Set once the user pans or zooms by hand; from then on the camera stays where they put it,
    // until a new route or new endpoints are chosen.
    var userMoved by remember { mutableStateOf(false) }

    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { m ->
            m.cameraPosition = CameraPosition.Builder().target(LatLng(20.0, 0.0)).zoom(1.0).build()
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.uiSettings.isCompassEnabled = false
            m.setStyle(Style.Builder().fromUri(MAP_STYLE_URL)) { st ->
                addRouteLayers(st, colors, density.density)
                style = st
            }
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) userMoved = true
            }
            m.addOnMapClickListener { latLng ->
                currentOnTap(GeoPoint(latLng.latitude, latLng.longitude))
                true
            }
            map = m
        }
    }

    // The MapLibre logo and attribution go top right, below the overlays, so the sheet never hides them.
    LaunchedEffect(map, topPx) {
        val ui = map?.uiSettings ?: return@LaunchedEffect
        val small = with(density) { SMALL_DP.roundToPx() }
        ui.setAttributionGravity(Gravity.TOP or Gravity.END)
        ui.setAttributionMargins(0, topPx, small, 0)
        ui.setLogoGravity(Gravity.TOP or Gravity.END)
        ui.setLogoMargins(0, topPx + small / 2, small + with(density) { LOGO_OFFSET_DP.roundToPx() }, 0)
    }

    // Route line; the camera fits a newly chosen route.
    LaunchedEffect(style, route) {
        val st = style ?: return@LaunchedEffect
        st.getSourceAs<GeoJsonSource>(SRC_ROUTE)?.setGeoJson(
            route?.takeIf { it.size >= 2 }?.let { pts ->
                FeatureCollection.fromFeature(
                    Feature.fromGeometry(LineString.fromLngLats(pts.map { Point.fromLngLat(it.lon, it.lat) })),
                )
            } ?: EMPTY,
        )
    }

    LaunchedEffect(style, start) { style?.getSourceAs<GeoJsonSource>(SRC_START)?.setGeoJson(pointOrEmpty(start)) }
    LaunchedEffect(style, destination) { style?.getSourceAs<GeoJsonSource>(SRC_DEST)?.setGeoJson(pointOrEmpty(destination)) }

    // The camera shows the route (or, without one, the chosen endpoints) in the part of the map
    // between the overlays. It fits again when that part changes size, as the sheet opens or
    // closes, unless the user has moved the map by hand or the camera is following the car.
    LaunchedEffect(route, start, destination) { userMoved = false }
    LaunchedEffect(map, style, route, start, destination, topPx, bottomPx, followCar) {
        val m = map ?: return@LaunchedEffect
        if (style == null || userMoved || (followCar && car != null)) return@LaunchedEffect
        delay(FIT_DELAY_MS) // let the sheet come to rest first
        val pts = route?.takeIf { it.size >= 2 } ?: listOfNotNull(start, destination)
        when {
            pts.size >= 2 && pts.first() != pts.last() || pts.size > 2 -> {
                val bounds = LatLngBounds.Builder().includes(pts.map { LatLng(it.lat, it.lon) }).build()
                m.easeCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad.left, pad.top, pad.right, pad.bottom), 600)
            }
            pts.isNotEmpty() -> m.easeCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(pts[0].lat, pts[0].lon))
                        .zoom(maxOf(m.cameraPosition.zoom, 13.0))
                        .padding(0.0, pad.top.toDouble(), 0.0, pad.bottom.toDouble())
                        .build(),
                ),
                600,
            )
        }
    }

    LaunchedEffect(style, car, carBearing, followCar, topPx, bottomPx) {
        style?.getSourceAs<GeoJsonSource>(SRC_CAR)?.setGeoJson(
            car?.let {
                val f = Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat))
                f.addNumberProperty(PROP_BEARING, carBearing)
                FeatureCollection.fromFeature(f)
            } ?: EMPTY,
        )
        val m = map
        if (car != null && followCar && m != null) {
            val zoom = maxOf(m.cameraPosition.zoom, 15.0)
            m.easeCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(car.lat, car.lon))
                        .zoom(zoom)
                        // Keep the car centred in the visible part of the map, between the overlays.
                        .padding(0.0, topPx.toDouble(), 0.0, bottomPx.toDouble())
                        .build(),
                ),
                400,
            )
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private const val FIT_DELAY_MS = 150L

private data class Padding(val left: Int, val top: Int, val right: Int, val bottom: Int)

private val EDGE_DP = 48.dp
private val SMALL_DP = 8.dp
private val LOGO_OFFSET_DP = 28.dp

private const val SRC_ROUTE = "route"
private const val SRC_START = "start"
private const val SRC_DEST = "dest"
private const val SRC_CAR = "car"
private const val IMG_CAR = "car-puck"
private const val PUCK_COLOR = 0xFF5A3FB5.toInt()
private const val PROP_BEARING = "bearing"
private val EMPTY: FeatureCollection = FeatureCollection.fromFeatures(emptyList<Feature>())

private fun addRouteLayers(st: Style, colors: SimColors, density: Float) {
    st.addSource(GeoJsonSource(SRC_ROUTE))
    st.addSource(GeoJsonSource(SRC_START))
    st.addSource(GeoJsonSource(SRC_DEST))
    st.addSource(GeoJsonSource(SRC_CAR))
    // A white casing under the route line keeps it readable on any map colour.
    st.addLayer(
        LineLayer("route-casing", SRC_ROUTE).withProperties(
            PropertyFactory.lineColor(android.graphics.Color.WHITE),
            PropertyFactory.lineWidth(9f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        ),
    )
    st.addLayer(
        LineLayer("route-line", SRC_ROUTE).withProperties(
            PropertyFactory.lineColor(colors.route.toArgb()),
            PropertyFactory.lineWidth(5f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        ),
    )
    st.addLayer(endpointLayer("start-dot", SRC_START, colors.start.toArgb()))
    st.addLayer(endpointLayer("dest-dot", SRC_DEST, colors.destination.toArgb()))
    st.addImage(IMG_CAR, carPuck(density))
    st.addLayer(
        SymbolLayer("car-arrow", SRC_CAR).withProperties(
            PropertyFactory.iconImage(IMG_CAR),
            PropertyFactory.iconRotate(Expression.get(PROP_BEARING)),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
        ),
    )
}

private fun pointOrEmpty(p: GeoPoint?): FeatureCollection =
    if (p == null) EMPTY else FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)))

private fun endpointLayer(id: String, source: String, color: Int) =
    CircleLayer(id, source).withProperties(
        PropertyFactory.circleRadius(7f),
        PropertyFactory.circleColor(color),
        PropertyFactory.circleStrokeColor(android.graphics.Color.WHITE),
        PropertyFactory.circleStrokeWidth(2.5f),
    )

/** A navigation arrow pointing up (north); the layer rotates it to the car's bearing. */
/**
 * The car on the map: a navigation puck, a purple disc with a white rim and a white arrow that
 * points where it drives, over a soft shadow. Its colours are fixed, not themed: the map is light
 * in both themes, and purple is the app's colour for "simulated location".
 */
private fun carPuck(density: Float): Bitmap {
    val size = (40 * density).toInt()
    val c = size / 2f
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val rim = 15 * density
    // Shadow: a slightly larger, faint dark disc.
    paint.color = 0x40000000
    canvas.drawCircle(c, c + 1 * density, rim + 2.5f * density, paint)
    paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(c, c, rim, paint)
    paint.color = PUCK_COLOR
    canvas.drawCircle(c, c, rim - 3 * density, paint)
    // Arrow, pointing up (north); the layer rotates it to the bearing.
    val a = 8.5f * density
    val arrow = Path().apply {
        moveTo(c, c - a)
        lineTo(c + a * 0.72f, c + a * 0.78f)
        lineTo(c, c + a * 0.38f)
        lineTo(c - a * 0.72f, c + a * 0.78f)
        close()
    }
    paint.color = android.graphics.Color.WHITE
    canvas.drawPath(arrow, paint)
    return bmp
}
