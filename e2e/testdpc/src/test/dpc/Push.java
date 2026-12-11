package test.dpc;

import android.app.admin.DevicePolicyManager;
import android.content.*;
import android.os.Bundle;
import android.os.Parcelable;
import android.util.Base64;
import android.util.Log;
import org.json.*;
import java.util.Iterator;

/**
 * --es pkg PACKAGE with either
 *   --es restrictions BASE64(JSON object)   sets the managed configuration
 *   --es always_on on|off                   sets or clears the always-on VPN
 */
public class Push extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        DevicePolicyManager policy = context.getSystemService(DevicePolicyManager.class);
        ComponentName admin = new ComponentName(context, Admin.class);
        String pkg = intent.getStringExtra("pkg");
        try {
            String alwaysOn = intent.getStringExtra("always_on");
            if (alwaysOn != null) {
                policy.setAlwaysOnVpnPackage(admin, alwaysOn.equals("on") ? pkg : null, false);
                Log.i("TestDPC", "always-on " + alwaysOn);
                return;
            }
            String json = new String(Base64.decode(intent.getStringExtra("restrictions"), Base64.DEFAULT), "UTF-8");
            policy.setApplicationRestrictions(admin, pkg, bundle(new JSONObject(json)));
            Log.i("TestDPC", "restrictions set");
        } catch (Exception e) {
            Log.e("TestDPC", "failed", e);
        }
    }

    private static Bundle bundle(JSONObject object) throws JSONException {
        Bundle result = new Bundle();
        for (Iterator<String> keys = object.keys(); keys.hasNext(); ) {
            String key = keys.next();
            Object value = object.get(key);
            if (value instanceof Boolean) {
                result.putBoolean(key, (Boolean) value);
            } else if (value instanceof JSONArray) {
                JSONArray array = (JSONArray) value;
                Parcelable[] items = new Parcelable[array.length()];
                for (int i = 0; i < items.length; i++) items[i] = bundle(array.getJSONObject(i));
                result.putParcelableArray(key, items);
            } else {
                result.putString(key, value.toString());
            }
        }
        return result;
    }
}
