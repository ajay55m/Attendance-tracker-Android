package com.app.fourscontracting;

import com.android.volley.NetworkResponse;
import com.android.volley.NoConnectionError;
import com.android.volley.TimeoutError;
import com.android.volley.VolleyError;
import com.app.fourscontracting.model.api.LabourManagementApi;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;

public class LabourManagementApiTest {

    @Test
    public void resolveErrorMessage_mapsTimeoutNoConnectionAndServerErrors() {
        assertEquals(
                "Server took too long to respond. Tap to retry.",
                LabourManagementApi.resolveErrorMessage(new TimeoutError(), "fallback"));

        assertEquals(
                "No internet connection. Check network and tap to retry.",
                LabourManagementApi.resolveErrorMessage(new NoConnectionError(), "fallback"));

        NetworkResponse server503 = new NetworkResponse(503, new byte[0], false, 0L, Collections.emptyList());
        assertEquals(
                "Server temporarily unavailable (503). Tap to retry.",
                LabourManagementApi.resolveErrorMessage(new VolleyError(server503), "fallback"));

        assertEquals(
                "fallback",
                LabourManagementApi.resolveErrorMessage(new VolleyError("other"), "fallback"));
    }
}
