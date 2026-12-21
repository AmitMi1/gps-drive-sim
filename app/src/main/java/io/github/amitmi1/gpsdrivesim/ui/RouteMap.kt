package io.github.amitmi1.gpsdrivesim.ui

import android.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.amitmi1.gpsdrivesim.core.GeoPoint
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** Vector map style from OpenFreeMap: free, no API key; MapLibre shows its attribution automatically. */
const val MAP_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

/**
 * MapLibre map showing the route, its start and destination, and the simulated car.
 * Taps on the map are reported through [onTap].
 */
@Composable
fun RouteMap(
    modifier: Modifier,
    route: List<GeoPoint>?,
    start: GeoPoint?,
    destination: GeoPoint?,
    car: GeoPoint?,
    /** The average-speed zone's stretch of the route, drawn over it. */
    zone: List<GeoPoint>?,
    followCar: Boolean,
    onTap: (GeoPoint) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val currentOnTap by rememberUpdatedState(onTap)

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
            m.setStyle(Style.Builder().fromUri(MAP_STYLE_URL)) { st ->
                st.addSource(GeoJsonSource(SRC_ROUTE))
                st.addSource(GeoJsonSource(SRC_START))
                st.addSource(GeoJsonSource(SRC_DEST))
                st.addSource(GeoJsonSource(SRC_CAR))
                st.addSource(GeoJsonSource(SRC_ZONE))
                st.addLayer(
                    LineLayer("route-line", SRC_ROUTE).withProperties(
                        PropertyFactory.lineColor(Color.parseColor("#1E6FD9")),
                        PropertyFactory.lineWidth(5f),
                        PropertyFactory.lineOpacity(0.85f),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    ),
                )
                st.addLayer(
                    LineLayer("zone-line", SRC_ZONE).withProperties(
                        PropertyFactory.lineColor(Color.parseColor("#F57C00")),
                        PropertyFactory.lineWidth(9f),
                        PropertyFactory.lineOpacity(0.8f),
                        PropertyFactory.lineCap(Property.LINE_CAP_BUTT),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    ),
                )
                st.addLayer(endpointLayer("start-dot", SRC_START, "#2E7D32"))
                st.addLayer(endpointLayer("dest-dot", SRC_DEST, "#C62828"))
                st.addLayer(
                    CircleLayer("car-dot", SRC_CAR).withProperties(
                        PropertyFactory.circleRadius(9f),
                        PropertyFactory.circleColor(Color.parseColor("#0B57D0")),
                        PropertyFactory.circleStrokeColor(Color.WHITE),
                        PropertyFactory.circleStrokeWidth(3f),
                    ),
                )
                style = st
            }
            m.addOnMapClickListener { latLng ->
                currentOnTap(GeoPoint(latLng.latitude, latLng.longitude))
                true
            }
            map = m
        }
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
        if (route != null && route.size >= 2 && !followCar) {
            val bounds = LatLngBounds.Builder().includes(route.map { LatLng(it.lat, it.lon) }).build()
            map?.easeCamera(CameraUpdateFactory.newLatLngBounds(bounds, 80), 600)
        }
    }

    LaunchedEffect(style, zone) {
        style?.getSourceAs<GeoJsonSource>(SRC_ZONE)?.setGeoJson(
            zone?.takeIf { it.size >= 2 }?.let { pts ->
                FeatureCollection.fromFeature(
                    Feature.fromGeometry(LineString.fromLngLats(pts.map { Point.fromLngLat(it.lon, it.lat) })),
                )
            } ?: EMPTY,
        )
    }

    LaunchedEffect(style, start) { style?.getSourceAs<GeoJsonSource>(SRC_START)?.setGeoJson(pointOrEmpty(start)) }
    LaunchedEffect(style, destination) { style?.getSourceAs<GeoJsonSource>(SRC_DEST)?.setGeoJson(pointOrEmpty(destination)) }

    // Without a route, show the typed endpoints.
    LaunchedEffect(map, start, destination, route == null) {
        val m = map ?: return@LaunchedEffect
        if (route != null) return@LaunchedEffect
        val pts = listOfNotNull(start, destination)
        when {
            pts.size == 2 && pts[0] != pts[1] ->
                m.easeCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(pts.map { LatLng(it.lat, it.lon) }).build(), 120), 600)
            pts.size == 1 -> m.easeCamera(CameraUpdateFactory.newLatLngZoom(LatLng(pts[0].lat, pts[0].lon), 13.0), 600)
        }
    }

    LaunchedEffect(style, car, followCar) {
        style?.getSourceAs<GeoJsonSource>(SRC_CAR)?.setGeoJson(pointOrEmpty(car))
        val m = map
        if (car != null && followCar && m != null) {
            val zoom = maxOf(m.cameraPosition.zoom, 15.0)
            m.easeCamera(CameraUpdateFactory.newLatLngZoom(LatLng(car.lat, car.lon), zoom), 400)
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private const val SRC_ROUTE = "route"
private const val SRC_START = "start"
private const val SRC_DEST = "dest"
private const val SRC_CAR = "car"
private const val SRC_ZONE = "zone"
private val EMPTY: FeatureCollection = FeatureCollection.fromFeatures(emptyList<Feature>())

private fun pointOrEmpty(p: GeoPoint?): FeatureCollection =
    if (p == null) EMPTY else FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)))

private fun endpointLayer(id: String, source: String, color: String) =
    CircleLayer(id, source).withProperties(
        PropertyFactory.circleRadius(7f),
        PropertyFactory.circleColor(Color.parseColor(color)),
        PropertyFactory.circleStrokeColor(Color.WHITE),
        PropertyFactory.circleStrokeWidth(2f),
    )
