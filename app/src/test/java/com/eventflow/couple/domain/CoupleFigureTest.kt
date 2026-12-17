package com.eventflow.couple.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoupleFigureTest {

    @Test
    fun effectiveHeight_fallsBackAndClamps() {
        assertEquals(170, CoupleFigure.effectiveHeight(0))
        assertEquals(140, CoupleFigure.effectiveHeight(120))
        assertEquals(210, CoupleFigure.effectiveHeight(260))
        assertEquals(183, CoupleFigure.effectiveHeight(183))
    }

    @Test
    fun heightScale_isProportionalToHeight() {
        assertEquals(1f, CoupleFigure.heightScale(170), 0.0001f)
        assertTrue(CoupleFigure.heightScale(195) > 1f)
        assertTrue(CoupleFigure.heightScale(150) < 1f)
        assertEquals(1f, CoupleFigure.heightScale(0), 0.0001f)
    }

    @Test
    fun headPat_needsAtLeast12cmGap() {
        assertTrue(CoupleFigure.canHeadPat(180, 165))
        assertFalse(CoupleFigure.canHeadPat(180, 170))
        assertFalse(CoupleFigure.canHeadPat(170, 170))
        // 未设置按 170 算：176 与未设置差 6cm，不能摸头
        assertFalse(CoupleFigure.canHeadPat(176, 0))
        assertTrue(CoupleFigure.canHeadPat(185, 0))
    }

    @Test
    fun nextAction_cyclesAndSkipsHeadPatWhenNotAllowed() {
        assertEquals(CoupleAction.HUG, CoupleFigure.nextAction(CoupleAction.HOLD, true))
        assertEquals(CoupleAction.HIGH_FIVE, CoupleFigure.nextAction(CoupleAction.HUG, true))
        assertEquals(CoupleAction.HEAD_PAT, CoupleFigure.nextAction(CoupleAction.HIGH_FIVE, true))
        // 摸摸头之后直接回到抱一下，不再出现 HOLD（牵着手）这一档
        assertEquals(CoupleAction.HUG, CoupleFigure.nextAction(CoupleAction.HEAD_PAT, true))

        // 身高差不够：HIGH_FIVE 之后回到 HUG，不出现 HEAD_PAT / HOLD
        assertEquals(CoupleAction.HUG, CoupleFigure.nextAction(CoupleAction.HIGH_FIVE, false))
        assertEquals(CoupleAction.HUG, CoupleFigure.nextAction(CoupleAction.HEAD_PAT, false))
    }

    @Test
    fun meIsTaller_comparesEffectiveHeights() {
        assertTrue(CoupleFigure.meIsTaller(182, 165))
        assertFalse(CoupleFigure.meIsTaller(165, 182))
        assertFalse(CoupleFigure.meIsTaller(0, 170))
    }
}
