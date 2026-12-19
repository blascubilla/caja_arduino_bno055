package com.geocota3d.geo

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object GeoMath {
    const val EARTH_RADIUS_M = 6_371_008.8

    /** Distancia de gran círculo (m). */
    fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * EARTH_RADIUS_M * atan2(sqrt(a), sqrt(1 - a))
    }

    /**
     * Proyección local equirectangular (este, norte) en metros respecto de un origen.
     * Error < 0,1 % para recorridos de pocos km: suficiente para comparar tracks.
     */
    fun toLocalXY(lat: Double, lon: Double, originLat: Double, originLon: Double): Pair<Double, Double> {
        val x = Math.toRadians(lon - originLon) * EARTH_RADIUS_M * cos(Math.toRadians(originLat))
        val y = Math.toRadians(lat - originLat) * EARTH_RADIUS_M
        return x to y
    }
}
