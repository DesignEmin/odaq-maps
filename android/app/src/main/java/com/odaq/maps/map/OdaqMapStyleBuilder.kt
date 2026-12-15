package com.odaq.maps.map

import com.odaq.maps.data.model.MapLayerType

/**
 * Generates authentic ODAQ MAPS vector & satellite MapLibre Style JSON v8.
 * - Uses OpenFreeMap (OpenStreetMap ODbL, commercial-use allowed, zero API key) vector tiles.
 * - Uses EOxCloudless Sentinel-2 (CC BY 4.0 attribution) for Satellite mode.
 * - Matte obsidian/graphite/off-white palette with realistic 3D extruded buildings.
 * - Zero purple, zero neon effects.
 */
object OdaqMapStyleBuilder {
    const val OPENFREEMAP_LIBERTY_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

    fun buildStyleJson(isDark: Boolean, layerType: MapLayerType): String {
        val enable3d = layerType == MapLayerType.VECTOR_3D
        val isSatellite = layerType == MapLayerType.SATELLITE

        val bg = if (isDark) "#0B0E13" else "#EEF1F5"
        val landuse = if (isDark) "#11161F" else "#E6EBF1"
        val park = if (isDark) "#13221C" else "#D5E8DB"
        val water = if (isDark) "#0E2034" else "#B8D6F0"
        val building2d = if (isDark) "#1A202B" else "#DCE2EA"
        val building3d = if (isDark) "#212836" else "#D4DCE6"
        val minorRoad = if (isDark) "#1E2530" else "#FFFFFF"
        val secondaryRoad = if (isDark) "#283242" else "#F8FAFC"
        val primaryRoad = if (isDark) "#324056" else "#F2E9D8"
        val motorway = if (isDark) "#2A4B7C" else "#D8E5F8"
        val motorwayCasing = if (isDark) "#162A48" else "#9AB9E6"
        val labelColor = if (isDark || isSatellite) "#F4F6F9" else "#161B23"
        val labelHalo = if (isDark || isSatellite) "#0B0E13" else "#F4F6F9"
        val roadLabelColor = if (isDark || isSatellite) "#D5DCE6" else "#2B3442"

        val satelliteSource = if (isSatellite) {
            """
            "eox_satellite": {
              "type": "raster",
              "tiles": [
                "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2024_3857/default/GoogleMapsCompatible/{z}/{y}/{x}.jpg"
              ],
              "tileSize": 256,
              "maxzoom": 15,
              "attribution": "Sentinel-2 cloudless by EOX IT Services GmbH (CC BY 4.0)"
            },
            """.trimIndent()
        } else ""

        val satelliteLayer = if (isSatellite) {
            """
            {
              "id": "satellite-imagery",
              "type": "raster",
              "source": "eox_satellite",
              "paint": { "raster-opacity": 1.0 }
            },
            """.trimIndent()
        } else ""

        val basePolygons = if (!isSatellite) {
            """
            {
              "id": "landuse-residential",
              "type": "fill",
              "source": "openmaptiles",
              "source-layer": "landuse",
              "filter": ["in", "class", "residential", "suburb", "neighbourhood", "commercial"],
              "paint": { "fill-color": "$landuse" }
            },
            {
              "id": "park-green",
              "type": "fill",
              "source": "openmaptiles",
              "source-layer": "park",
              "paint": { "fill-color": "$park" }
            },
            {
              "id": "landcover-grass",
              "type": "fill",
              "source": "openmaptiles",
              "source-layer": "landcover",
              "filter": ["in", "class", "grass", "wood", "park"],
              "paint": { "fill-color": "$park", "fill-opacity": 0.7 }
            },
            {
              "id": "water",
              "type": "fill",
              "source": "openmaptiles",
              "source-layer": "water",
              "paint": { "fill-color": "$water" }
            },
            {
              "id": "waterway",
              "type": "line",
              "source": "openmaptiles",
              "source-layer": "waterway",
              "paint": { "line-color": "$water", "line-width": 1.5 }
            },
            """.trimIndent()
        } else ""

        val buildingLayer = when {
            isSatellite -> ""
            enable3d -> """
            {
              "id": "buildings-3d",
              "type": "fill-extrusion",
              "source": "openmaptiles",
              "source-layer": "building",
              "minzoom": 13.5,
              "paint": {
                "fill-extrusion-color": "$building3d",
                "fill-extrusion-height": ["coalesce", ["get", "render_height"], 10],
                "fill-extrusion-base": ["coalesce", ["get", "render_min_height"], 0],
                "fill-extrusion-opacity": 0.86
              }
            },
            """.trimIndent()
            else -> """
            {
              "id": "buildings-2d",
              "type": "fill",
              "source": "openmaptiles",
              "source-layer": "building",
              "minzoom": 13,
              "paint": {
                "fill-color": "$building2d",
                "fill-outline-color": "${if (isDark) "#27303F" else "#C8D1DC"}"
              }
            },
            """.trimIndent()
        }

        val roadOpacity = if (isSatellite) "0.78" else "1.0"

        return """
        {
          "version": 8,
          "name": "ODAQ MAPS",
          "sources": {
            $satelliteSource
            "openmaptiles": {
              "type": "vector",
              "url": "https://tiles.openfreemap.org/planet"
            }
          },
          "sprite": "https://tiles.openfreemap.org/sprites/ofm_f384/ofm",
          "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
          "layers": [
            {
              "id": "background",
              "type": "background",
              "paint": { "background-color": "$bg" }
            },
            $satelliteLayer
            $basePolygons
            {
              "id": "road-service",
              "type": "line",
              "source": "openmaptiles",
              "source-layer": "transportation",
              "minzoom": 13,
              "filter": ["in", "class", "service", "track", "path"],
              "layout": { "line-cap": "round", "line-join": "round" },
              "paint": {
                "line-color": "$minorRoad",
                "line-opacity": $roadOpacity,
                "line-width": ["interpolate", ["linear"], ["zoom"], 13, 1.0, 17, 4.5]
              }
            },
            {
              "id": "road-minor",
              "type": "line",
              "source": "openmaptiles",
              "source-layer": "transportation",
              "minzoom": 11,
              "filter": ["in", "class", "minor", "tertiary"],
              "layout": { "line-cap": "round", "line-join": "round" },
              "paint": {
                "line-color": "$minorRoad",
                "line-opacity": $roadOpacity,
                "line-width": ["interpolate", ["linear"], ["zoom"], 11, 1.2, 16, 8.0]
              }
            },
            {
              "id": "road-secondary",
              "type": "line",
              "source": "openmaptiles",
              "source-layer": "transportation",
              "minzoom": 9,
              "filter": ["==", "class", "secondary"],
              "layout": { "line-cap": "round", "line-join": "round" },
              "paint": {
                "line-color": "$secondaryRoad",
                "line-opacity": $roadOpacity,
                "line-width": ["interpolate", ["linear"], ["zoom"], 9, 1.2, 16, 10.5]
              }
            },
            {
              "id": "road-primary",
              "type": "line",
              "source": "openmaptiles",
              "source-layer": "transportation",
              "minzoom": 7,
              "filter": ["in", "class", "primary", "trunk"],
              "layout": { "line-cap": "round", "line-join": "round" },
              "paint": {
                "line-color": "$primaryRoad",
                "line-opacity": $roadOpacity,
                "line-width": ["interpolate", ["linear"], ["zoom"], 7, 1.3, 16, 12.0]
              }
            },
            {
              "id": "road-motorway-casing",
              "type": "line",
              "source": "openmaptiles",
              "source-layer": "transportation",
              "minzoom": 5,
              "filter": ["==", "class", "motorway"],
              "layout": { "line-cap": "round", "line-join": "round" },
              "paint": {
                "line-color": "$motorwayCasing",
                "line-opacity": $roadOpacity,
                "line-width": ["interpolate", ["linear"], ["zoom"], 5, 2.2, 16, 16.0]
              }
            },
            {
              "id": "road-motorway",
              "type": "line",
              "source": "openmaptiles",
              "source-layer": "transportation",
              "minzoom": 5,
              "filter": ["==", "class", "motorway"],
              "layout": { "line-cap": "round", "line-join": "round" },
              "paint": {
                "line-color": "$motorway",
                "line-opacity": $roadOpacity,
                "line-width": ["interpolate", ["linear"], ["zoom"], 5, 1.4, 16, 13.0]
              }
            },
            $buildingLayer
            {
              "id": "boundary-country",
              "type": "line",
              "source": "openmaptiles",
              "source-layer": "boundary",
              "filter": ["==", "admin_level", 2],
              "paint": {
                "line-color": "${if (isDark) "#46556E" else "#8B99AE"}",
                "line-width": 1.4,
                "line-dasharray": [4, 2]
              }
            },
            {
              "id": "road-labels",
              "type": "symbol",
              "source": "openmaptiles",
              "source-layer": "transportation_name",
              "minzoom": 12,
              "layout": {
                "symbol-placement": "line",
                "text-field": ["coalesce", ["get", "name:tr"], ["get", "name"]],
                "text-font": ["Noto Sans Regular"],
                "text-size": ["interpolate", ["linear"], ["zoom"], 12, 10, 16, 13]
              },
              "paint": {
                "text-color": "$roadLabelColor",
                "text-halo-color": "$labelHalo",
                "text-halo-width": 1.4
              }
            },
            {
              "id": "poi-labels",
              "type": "symbol",
              "source": "openmaptiles",
              "source-layer": "poi",
              "minzoom": 14,
              "layout": {
                "text-field": ["coalesce", ["get", "name:tr"], ["get", "name"]],
                "text-font": ["Noto Sans Regular"],
                "text-size": 11,
                "text-max-width": 8
              },
              "paint": {
                "text-color": "$roadLabelColor",
                "text-halo-color": "$labelHalo",
                "text-halo-width": 1.3
              }
            },
            {
              "id": "place-towns",
              "type": "symbol",
              "source": "openmaptiles",
              "source-layer": "place",
              "filter": ["in", "class", "town", "village", "suburb", "neighbourhood"],
              "minzoom": 9,
              "layout": {
                "text-field": ["coalesce", ["get", "name:tr"], ["get", "name"]],
                "text-font": ["Noto Sans Regular"],
                "text-size": ["interpolate", ["linear"], ["zoom"], 9, 11, 14, 14]
              },
              "paint": {
                "text-color": "$labelColor",
                "text-halo-color": "$labelHalo",
                "text-halo-width": 1.6
              }
            },
            {
              "id": "place-cities",
              "type": "symbol",
              "source": "openmaptiles",
              "source-layer": "place",
              "filter": ["in", "class", "city", "capital"],
              "layout": {
                "text-field": ["coalesce", ["get", "name:tr"], ["get", "name"]],
                "text-font": ["Noto Sans Bold"],
                "text-size": ["interpolate", ["linear"], ["zoom"], 4, 11, 12, 18]
              },
              "paint": {
                "text-color": "$labelColor",
                "text-halo-color": "$labelHalo",
                "text-halo-width": 1.8
              }
            }
          ]
        }
        """.trimIndent()
    }
}
