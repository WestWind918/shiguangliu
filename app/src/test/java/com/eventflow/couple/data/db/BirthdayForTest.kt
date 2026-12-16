package com.eventflow.couple.data.db

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BirthdayForTest {

    private val me = "uid-a"
    private val partner = "uid-b"

    @Test
    fun creatorSeesOwnSelectionDirectly() {
        assertTrue(BirthdayFor.isSubjectSelf(BirthdayFor.SELF, ownerUid = me, viewerUid = me))
        assertFalse(BirthdayFor.isSubjectSelf(BirthdayFor.PARTNER, ownerUid = me, viewerUid = me))
    }

    @Test
    fun partnerDeviceFlipsPerspective() {
        // 我创建「我的生日」→ 对方看到的是 TA 的生日
        assertFalse(BirthdayFor.isSubjectSelf(BirthdayFor.SELF, ownerUid = me, viewerUid = partner))
        // 我创建「对方的生日」→ 对方看到的其实是自己的生日
        assertTrue(BirthdayFor.isSubjectSelf(BirthdayFor.PARTNER, ownerUid = me, viewerUid = partner))
    }
}
