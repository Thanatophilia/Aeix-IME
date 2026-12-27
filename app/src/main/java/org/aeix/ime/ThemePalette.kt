package org.aeix.ime

internal class ThemePalette(val dark: Boolean) {
    fun color(light: Int): Int {
        if (!dark) return light
        return when (light) {
            0xFFF2F2F7.toInt() -> 0xFF121318.toInt()
            0xFFFFFFFF.toInt(), 0xFFFDFEFF.toInt() -> 0xFF30343C.toInt()
            0xFF1C1C1E.toInt(), 0xFF000000.toInt() -> 0xFFF4F5F7.toInt()
            0xFF20242A.toInt(), 0xFF202832.toInt(), 0xFF263240.toInt(),
            0xFF303741.toInt(), 0xFF424B57.toInt(), 0xFF454B55.toInt(),
            0xFF404958.toInt() -> 0xFFEDF0F5.toInt()
            0xFF63636B.toInt(), 0xFF66707E.toInt(), 0xFF596474.toInt(),
            0xFF748090.toInt() -> 0xFFB5BECC.toInt()
            0xFF24578C.toInt() -> 0xFFA8C7FA.toInt()
            0xFF174F7F.toInt() -> 0xFFB9D6FF.toInt()
            0xFFE8EFF7.toInt() -> 0xFF293B55.toInt()
            0xFFE5E7EB.toInt() -> 0xFF171A20.toInt()
            0xFFE5E9EF.toInt() -> 0xFF20252D.toInt()
            0xFFF5F7FA.toInt() -> 0xFF1C2027.toInt()
            0xFFF1F4F8.toInt() -> 0xFF242A34.toInt()
            0xFFCCD3DD.toInt() -> 0xFF252D39.toInt()
            0xFFC5DAF5.toInt() -> 0xFF354E72.toInt()
            0xFFB7C9E2.toInt() -> 0xFF506784.toInt()
            0xFFCED8E5.toInt(), 0xFFD5E2F1.toInt(), 0xFFD1E2F4.toInt(),
            0xFFDCEBFA.toInt() -> 0xFF334B6A.toInt()
            0xFFCAD1DC.toInt(), 0xFFD8DEE7.toInt(), 0xFFDDE2EA.toInt(),
            0xFFD4DCE5.toInt(), 0xFFD1D1D6.toInt(), 0xFFE5E5EA.toInt() -> 0xFF495462.toInt()
            0xFFB7C2D0.toInt() -> 0xFF6A778B.toInt()
            0xFF9CA5B0.toInt() -> 0xFF8792A3.toInt()
            0xFFC62828.toInt(), 0xFFB3261E.toInt() -> 0xFFFFB4AB.toInt()
            0xFF168C83.toInt() -> 0xFF78D8CB.toInt()
            0x2024578C, 0x1F24578C -> 0x30A8C7FA
            0x303F688C, 0x263F688C -> 0x36A8C7FA
            0x224A5A70 -> 0x40B9D6FF
            else -> light
        }
    }

    companion object {
        val LIGHT = ThemePalette(false)
        val DARK = ThemePalette(true)
    }
}
