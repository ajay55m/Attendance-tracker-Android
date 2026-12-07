package com.app.fourscontracting;

import com.app.fourscontracting.model.entity.User;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class UserIdentityTest {

    @Test
    public void parsesEmployeeIdAndDepartmentForLabourRequests() {
        User user = new User("{\"uid\":\"142\",\"empid\":\"31\",\"dept_id\":\"15\"}");

        assertEquals("142", user.uid);
        assertEquals("31", user.staffId);
        assertEquals(15, user.deptId);
    }
}
