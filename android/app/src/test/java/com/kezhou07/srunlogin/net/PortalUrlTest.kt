package com.kezhou07.srunlogin.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PortalUrlTest {

    @Test
    fun pageUrlPointsDirectlyAtHttpsPortalPage() {
        assertEquals(
            "https://172.31.8.202/srun_portal_pc?ac_id=8&theme=pro-new",
            PortalUrl.pageUrl("https://172.31.8.202", "8")
        )
    }

    @Test
    fun pageUrlKeepsBasePathAndEncodesAcId() {
        assertEquals(
            "https://portal.example.edu/srun/srun_portal_pc?ac_id=8&theme=pro-new",
            PortalUrl.pageUrl("https://portal.example.edu/srun/", "8")
        )
        assertEquals(
            "https://172.31.8.202/srun_portal_pc?ac_id=1%2B2&theme=pro-new",
            PortalUrl.pageUrl("https://172.31.8.202", "1+2")
        )
    }

    @Test
    fun pageUrlRejectsInvalidBaseOrAcId() {
        assertNull(PortalUrl.pageUrl("http://172.31.8.202", "8"))
        assertNull(PortalUrl.pageUrl("https://172.31.8.202", ""))
        assertNull(PortalUrl.pageUrl("https://172.31.8.202", "8 9"))
        assertEquals(
            "https://172.31.8.202/srun_portal_pc?ac_id=8&theme=pro-new",
            PortalUrl.pageUrl("https://172.31.8.202", " 8 ")
        )
    }
}
