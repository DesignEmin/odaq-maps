package com.odaq.maps.map

import com.odaq.maps.data.model.MapLayerType

/**
 * Generates authentic ODAQ MAPS 2.0 vector & satellite MapLibre Style JSON v8.
 * - Uses OpenFreeMap (OpenStreetMap ODbL, commercial-use allowed, zero API key) vector tiles.
 * - Uses EOxCloudless Sentinel-2 (CC BY 4.0 attribution) for Satellite mode.
 * - Distinct road hierarchy with crisp casings, readable 3D extruded buildings, balanced parks/water,
 *   and zoom-tiered non-overlapping typography in Day, Night (deep navy-graphite), and AMOLED themes.
 * - Strictly zero purple, zero neon effects.
 */
object OdaqMapStyleBuilder {
    const val OPENFREEMAP_LIBERTY_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

    fun buildStyleJson(
        isDark: Boolean,
        layerType: MapLayerType,
        isAmoled: Boolean = false
    ): String {
        val enable3d = layerType == MapLayerType.VECTOR_3D
        val isSatellite = layerType == MapLayerType.SATELLITE
        val amoled = isDark && isAmoled

        val bg = when {
            amoled -> "#05070B"
            isDark -> "#0D131E"
            else -> "#ECEFF4"
        }
        val landuse = when {
            amoled -> "#0A0E15"
            isDark -> "#121926"
            else -> "#E3E8F0"
        }
        val industrial = when {
            amoled -> "#0D1118"
            isDark -> "#161E2C"
            else -> "#DDE3EC"
        }
        val park = when {
            amoled -> "#0E2318"
            isDark -> "#183628"
            else -> "#CBE3CE"
        }
        val forest = when {
            amoled -> "#0B1C14"
            isDark -> "#142D21"
            else -> "#BDD9C1"
        }
        val water = when {
            amoled -> "#071525"
            isDark -> "#0C2138"
            else -> "#A8D0F2"
        }
        val building2d = when {
            amoled -> "#121822"
            isDark -> "#1B2433"
            else -> "#D5DDE8"
        }
        val building2dOutline = when {
            amoled -> "#1D2636"
            isDark -> "#283449"
            else -> "#BFCAD8"
        }
        val building3d = when {
            amoled -> "#161E2C"
            isDark -> "#1E293C"
            else -> "#CFD8E4"
        }
        val minorRoadCasing = when {
            amoled -> "#0E131D"
            isDark -> "#151D2B"
            else -> "#CBD4E1"
        }
        val minorRoad = when {
            amoled -> "#18202E"
            isDark -> "#222D40"
            else -> "#FFFFFF"
        }
        val secondaryCasing = when {
            amoled -> "#121927"
            isDark -> "#1A2436"
            else -> "#BAC6D6"
        }
        val secondaryRoad = when {
            amoled -> "#222E42"
            isDark -> "#2E3D55"
            else -> "#F9FBFD"
        }
        val primaryCasing = when {
            amoled -> "#192438"
            isDark -> "#22314A"
            else -> "#C9B99B"
        }
        val primaryRoad = when {
            amoled -> "#2E3F5B"
            isDark -> "#3B4E6E"
            else -> "#F3E4C6"
        }
        val motorwayCasing = when {
            amoled -> "#12294D"
            isDark -> "#163566"
            else -> "#7EA6DF"
        }
        val motorway = when {
            amoled -> "#214B8C"
            isDark -> "#2B5DAA"
            else -> "#C8DDF9"
        }
        val labelColor = if (isDark || isSatellite) "#FFFFFF" else "#151C26"
        val subLabelColor = if (isDark || isSatellite) "#D4E0F0" else "#3C4859"
        val labelHalo = when {
            isSatellite -> "#060910"
            amoled -> "#020408"
            isDark -> "#0A0F18"
            else -> "#F5F7FA"
        }
        val roadLabelColor = if (isDark || isSatellite) "#EDF3FB" else "#232D3B"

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
              "id": "landuse-industrial",
              "type": "fill",
              "source": "openmaptiles",
              "source-layer": "landuse",
              "filter": ["in", "class", "industrial", "railway", "retail"],
              "paint": { "fill-color": "$industrial" }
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
              "filter": ["in", "class", "grass", "park"],
              "paint": { "fill-color": "$park", "fill-opacity": 0.78 }
            },
            {
              "id": "landcover-wood",
              "type": "fill",
              "source": "openmaptiles",
              "source-layer": "landcover",
              "filter": ["==", "class", "wood"],
              "paint": { "fill-color": "$forest", "fill-opacity": 0.72 }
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
              "paint": { "line-color": "$water", "line-width": ["interpolate", ["linear"], ["zoom"], 8, 0.8, 15, 2.8] }
            },
            """.trimIndent()
        } else ""

        val buildingLayer = when {
            isSatellite -> ""
            enable3d -> """
            {
              "id": "buildings-footprint",
              "type": "fill",
              "source": "openmaptiles",
              "source-layer": "building",
              "minzoom": 13,
              "maxzoom": 15.0,
              "paint": {
                "fill-color": "$building2d",
                "fill-outline-color": "$building2dOutline"
              }
            },
            {
              "id": "buildings-3d",
              "type": "fill-extrusion",
              "source": "openmaptiles",
              "source-layer": "building",
              "minzoom": 14.5,
              "paint": {
                "fill-extrusion-color": "$building3d",
                "fill-extrusion-height": ["min", ["coalesce", ["get", "render_height"], 10], 42],
                "fill-extrusion-base": ["coalesce", ["get", "render_min_height"], 0],
                "fill-extrusion-opacity": 0.62,
                "fill-extrusion-vertical-gradient": true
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
                "fill-outline-color": "$building2dOutline"
              }
            },
            """.trimIndent()
        }

        val roadOpacity = if (isSatellite) "0.74" else "1.0"

        return """
        {
          "version": 8,
          "name": "ODAQ MAPS 2.0",
          "sources": {
            $satelliteSource
            "openmaptiles": {
              "type": "vector",
              "url": "https://tiles.openfreemap.org/planet"
            }
          },
          "sprite": "https://tiles.openfreemap.org/sprites/ofm_f384/ofm",
          "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
          "light": {
            "anchor": "viewport",
            "color": "${if (isDark) "#B7C9E6" else "#FFFFFF"}",
            "intensity": ${if (isDark) 0.42 else 0.32}
          },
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
              "minzoom": 13.5,
              "filter": ["in", "class", "service", "track", "path"],
              "layout": { "line-cap": "round", "line-join": "round" },
              "paint": {
                "line-color": "$minorRoad",
                "line-opacity": $roadOpacity,
                "line-width": ["interpolate", ["linear"], ["zoom"], 13.5, 1.0, 17, 4.2]
              }
            },
            {
              "id": "road-minor-casing",
              "type": "line",
              "source": "openmaptiles",
              "source-layer": "transportation",
              "minzoom": 12.5,
              "filter": ["in", "class", "minor", "tertiary"],
              "layout": { "line-cap": "round", "line-join": "round" },
              "paint": {
                "line-color": "$minorRoadCasing",
                "line-opacity": $roadOpacity,
                "line-width": ["interpolate", ["linear"], ["zoom"], 12.5, 2.8, 16, 10.5]
              }
            },
            {
              "id": "road-minor",
              "type": "line",
              "source": "openmaptiles",
              "source-layer": "transportation",
              "minzoom": 11.5,
              "filter": ["in", "class", "minor", "tertiary"],
              "layout": { "line-cap": "round", "line-join": "round" },
              "paint": {
                "line-color": "$minorRoad",
                "line-opacity": $roadOpacity,
                "line-width": ["interpolate", ["linear"], ["zoom"], 11.5, 1.3, 16, 8.2]
              }
            },
            {
              "id": "road-secondary-casing",
              "type": "line",
              "source": "openmaptiles",
              "source-layer": "transportation",
              "minzoom": 10,
              "filter": ["==", "class", "secondary"],
              "layout": { "line-cap": "round", "line-join": "round" },
              "paint": {
                "line-color": "$secondaryCasing",
                "line-opacity": $roadOpacity,
                "line-width": ["interpolate", ["linear"], ["zoom"], 10, 2.6, 16, 13.2]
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
                "line-width": ["interpolate", ["linear"], ["zoom"], 9, 1.3, 16, 10.6]
              }
            },
            {
              "id": "road-primary-casing",
              "type": "line",
              "source": "openmaptiles",
              "source-layer": "transportation",
              "minzoom": 8,
              "filter": ["in", "class", "primary", "trunk"],
              "layout": { "line-cap": "round", "line-join": "round" },
              "paint": {
                "line-color": "$primaryCasing",
                "line-opacity": $roadOpacity,
                "line-width": ["interpolate", ["linear"], ["zoom"], 8, 2.5, 16, 15.2]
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
                "line-width": ["interpolate", ["linear"], ["zoom"], 7, 1.4, 16, 12.2]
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
                "line-width": ["interpolate", ["linear"], ["zoom"], 5, 2.6, 16, 17.5]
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
                "line-width": ["interpolate", ["linear"], ["zoom"], 5, 1.5, 16, 13.8]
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
              "minzoom": 12.5,
              "layout": {
                "symbol-placement": "line",
                "symbol-spacing": 320,
                "text-field": ["coalesce", ["get", "name:tr"], ["get", "name"]],
                "text-font": ["Noto Sans Regular"],
                "text-size": ["interpolate", ["linear"], ["zoom"], 12.5, 10, 16, 13],
                "text-padding": 6
              },
              "paint": {
                "text-color": "$roadLabelColor",
                "text-halo-color": "$labelHalo",
                "text-halo-width": 1.6
              }
            },
            {
              "id": "poi-labels",
              "type": "symbol",
              "source": "openmaptiles",
              "source-layer": "poi",
              "minzoom": 15,
              "layout": {
                "text-field": ["coalesce", ["get", "name:tr"], ["get", "name"]],
                "text-font": ["Noto Sans Regular"],
                "text-size": 11,
                "text-max-width": 8,
                "text-padding": 8,
                "text-optional": true
              },
              "paint": {
                "text-color": "$subLabelColor",
                "text-halo-color": "$labelHalo",
                "text-halo-width": 1.4
              }
            },
            {
              "id": "place-neighbourhoods",
              "type": "symbol",
              "source": "openmaptiles",
              "source-layer": "place",
              "filter": ["in", "class", "suburb", "neighbourhood"],
              "minzoom": 12,
              "layout": {
                "text-field": ["coalesce", ["get", "name:tr"], ["get", "name"]],
                "text-font": ["Noto Sans Regular"],
                "text-size": ["interpolate", ["linear"], ["zoom"], 12, 11, 15, 13],
                "text-padding": 10
              },
              "paint": {
                "text-color": "$subLabelColor",
                "text-halo-color": "$labelHalo",
                "text-halo-width": 1.6
              }
            },
            {
              "id": "place-towns",
              "type": "symbol",
              "source": "openmaptiles",
              "source-layer": "place",
              "filter": ["in", "class", "town", "village"],
              "minzoom": 8.5,
              "layout": {
                "text-field": ["coalesce", ["get", "name:tr"], ["get", "name"]],
                "text-font": ["Noto Sans Bold"],
                "text-size": ["interpolate", ["linear"], ["zoom"], 8.5, 11, 13, 14.5],
                "text-padding": 10
              },
              "paint": {
                "text-color": "$labelColor",
                "text-halo-color": "$labelHalo",
                "text-halo-width": 1.8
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
                "text-size": ["interpolate", ["linear"], ["zoom"], 4, 11, 12, 19],
                "text-padding": 12
              },
              "paint": {
                "text-color": "$labelColor",
                "text-halo-color": "$labelHalo",
                "text-halo-width": 2.0
              }
            }
          ]
        }
        """.trimIndent()
    }
}
