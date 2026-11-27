package io.github.bickworld555.hiddenchat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import org.json.JSONObject

/**
 * Stage 3 structured attachments. These build the SAME `location:`/`contact:` content strings the web composes
 * (src/geo.js locationContent/contactContent), sealed + sent through [NativeSend.sendText] (with a display label
 * override so the sender's bubble reads "📍 Location"/"👤 Contact", exactly as the recipient renders it via
 * MessagePreview). No media upload — these are small structured payloads carried inside the encryption.
 */
object NativeLocation {
    /** This device's best last-known position as a `location:{lat,lon,accuracy?}` content string, or null. Requires a
     *  granted location permission (the caller requests it first); never throws. */
    fun current(context: Context): String? {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        var best: Location? = null
        try {
            for (provider in lm.getProviders(true)) {
                val loc = try { lm.getLastKnownLocation(provider) } catch (denied: SecurityException) { null } ?: continue
                if (best == null || loc.accuracy < best!!.accuracy) best = loc
            }
        } catch (denied: SecurityException) { return null }
        val loc = best ?: return null
        val payload = JSONObject()
            .put("lat", Math.round(loc.latitude * 1e6) / 1e6)
            .put("lon", Math.round(loc.longitude * 1e6) / 1e6)
        if (loc.hasAccuracy()) payload.put("accuracy", Math.round(loc.accuracy))
        return "location:$payload"
    }
}

/** Builds the `contact:{…}` content for sharing a Hidden Messenger contact's card (web src/geo.js contactContent). */
object NativeContactCard {
    fun contentFor(id: String, name: String, avatar: String): String {
        val handle = name.removePrefix("@")
        val initials = handle.take(2).uppercase()
        val payload = JSONObject()
            .put("id", id)
            .put("name", name.take(120))
            .put("username", handle.take(40))
            .put("initials", initials)
            .put("color", "blue")
            .put("avatar", if (avatar.isNotEmpty()) avatar else JSONObject.NULL)
        return "contact:$payload"
    }
}
