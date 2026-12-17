package com.openscan.app.domain

import kotlin.math.abs

/** Esquina normalizada (0..1) relativa a la imagen ya enderezada. */
data class Corner(val x: Float, val y: Float)

/** Cuadrilátero de recorte. Orden: arriba-izq, arriba-der, abajo-der, abajo-izq. */
data class Quad(
    val topLeft: Corner,
    val topRight: Corner,
    val bottomRight: Corner,
    val bottomLeft: Corner
) {
    fun toList(): List<Corner> = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun withCorner(index: Int, corner: Corner): Quad = when (index) {
        0 -> copy(topLeft = corner)
        1 -> copy(topRight = corner)
        2 -> copy(bottomRight = corner)
        3 -> copy(bottomLeft = corner)
        else -> this
    }

    /** [x0,y0,x1,y1,x2,y2,x3,y3] en píxeles. */
    fun toPixels(width: Int, height: Int): FloatArray {
        val out = FloatArray(8)
        toList().forEachIndexed { i, c ->
            out[i * 2] = c.x * width
            out[i * 2 + 1] = c.y * height
        }
        return out
    }

    /** Válido si es convexo (sin cruzarse) y con área mínima. */
    fun isValid(): Boolean {
        val p = toList()
        var positive = 0
        var negative = 0
        for (i in 0 until 4) {
            val a = p[i]
            val b = p[(i + 1) % 4]
            val c = p[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            when {
                cross > 1e-6f -> positive++
                cross < -1e-6f -> negative++
                else -> return false
            }
        }
        if (positive != 4 && negative != 4) return false
        var area = 0f
        for (i in 0 until 4) {
            val a = p[i]
            val b = p[(i + 1) % 4]
            area += a.x * b.y - b.x * a.y
        }
        return abs(area) / 2f > 0.01f
    }

    companion object {
        fun full() = Quad(Corner(0f, 0f), Corner(1f, 0f), Corner(1f, 1f), Corner(0f, 1f))

        fun inset(margin: Float): Quad {
            val m = margin.coerceIn(0f, 0.4f)
            val e = 1f - m
            return Quad(Corner(m, m), Corner(e, m), Corner(e, e), Corner(m, e))
        }

        /** Esquinas iniciales: ligeramente hacia dentro para que los puntos sean visibles. */
        fun initial() = inset(0.06f)
    }
}
