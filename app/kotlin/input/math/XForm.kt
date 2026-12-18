package com.winlite.input.math

object XForm {
    private val temporary = getInstance()

    @JvmStatic
    fun getInstance(): FloatArray = identity(FloatArray(6))

    @JvmStatic
    fun identity(xform: FloatArray): FloatArray = set(xform, 0f, 0f, 1f, 1f)

    @JvmStatic
    fun set(
        xform: FloatArray,
        n11: Float,
        n12: Float,
        n21: Float,
        n22: Float,
        dx: Float,
        dy: Float,
    ): FloatArray {
        xform[0] = n11
        xform[1] = n12
        xform[2] = n21
        xform[3] = n22
        xform[4] = dx
        xform[5] = dy
        return xform
    }

    @JvmStatic
    fun set(xform: FloatArray, tx: Float, ty: Float, sx: Float, sy: Float): FloatArray =
        set(xform, sx, 0f, 0f, sy, tx, ty)

    @JvmStatic
    fun makeTranslation(xform: FloatArray, x: Float, y: Float): FloatArray =
        set(xform, x, y, 1f, 1f)

    @JvmStatic
    fun makeScale(xform: FloatArray, x: Float, y: Float): FloatArray =
        set(xform, 0f, 0f, x, y)

    @JvmStatic
    fun makeRotation(xform: FloatArray, angle: Float): FloatArray {
        val cosine = Math.cos(angle.toDouble()).toFloat()
        val sine = Math.sin(angle.toDouble()).toFloat()
        return set(xform, cosine, sine, -sine, cosine, 0f, 0f)
    }

    @JvmStatic
    @Synchronized
    fun translate(xform: FloatArray, x: Float, y: Float): FloatArray =
        multiply(xform, xform, makeTranslation(temporary, x, y))

    @JvmStatic
    @Synchronized
    fun scale(xform: FloatArray, x: Float, y: Float): FloatArray =
        multiply(xform, xform, makeScale(temporary, x, y))

    @JvmStatic
    @Synchronized
    fun rotate(xform: FloatArray, angle: Float): FloatArray =
        multiply(xform, xform, makeRotation(temporary, angle))

    @JvmStatic
    fun multiply(result: FloatArray, left: FloatArray, right: FloatArray): FloatArray {
        // The destination may be either of the source arrays.
        val a0 = left[0]
        val a1 = left[1]
        val a2 = left[2]
        val a3 = left[3]
        val a4 = left[4]
        val a5 = left[5]
        val b0 = right[0]
        val b1 = right[1]
        val b2 = right[2]
        val b3 = right[3]
        val b4 = right[4]
        val b5 = right[5]
        result[0] = a0 * b0 + a1 * b2
        result[1] = a0 * b1 + a1 * b3
        result[2] = a2 * b0 + a3 * b2
        result[3] = a2 * b1 + a3 * b3
        result[4] = a4 * b0 + a5 * b2 + b4
        result[5] = a4 * b1 + a5 * b3 + b5
        return result
    }

    @JvmStatic
    fun transformPoint(xform: FloatArray, x: Float, y: Float): FloatArray =
        transformPoint(xform, x, y, FloatArray(2))

    @JvmStatic
    fun transformPoint(xform: FloatArray, x: Float, y: Float, result: FloatArray): FloatArray {
        result[0] = xform[0] * x + xform[2] * y + xform[4]
        result[1] = xform[1] * x + xform[3] * y + xform[5]
        return result
    }
}
