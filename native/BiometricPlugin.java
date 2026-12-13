package __PKG__;

import android.content.pm.PackageManager;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * فتح التطبيق بالبصمة.
 * available()    -> {ok}      هل يوجد مستشعر وبصمة مسجّلة
 * authenticate() -> {ok, cancelled?, code?}
 */
@CapacitorPlugin(name = "Biometric")
public class BiometricPlugin extends Plugin {

    @PluginMethod
    public void available(PluginCall call) {
        boolean ok = false;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                BiometricManager bm = getContext().getSystemService(BiometricManager.class);
                ok = bm != null && bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                        == BiometricManager.BIOMETRIC_SUCCESS;
            } else if (Build.VERSION.SDK_INT >= 29) {
                BiometricManager bm = getContext().getSystemService(BiometricManager.class);
                ok = bm != null && bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS;
            } else if (Build.VERSION.SDK_INT >= 28) {
                ok = getContext().getPackageManager().hasSystemFeature(PackageManager.FEATURE_FINGERPRINT);
            }
        } catch (Exception e) {
            ok = false;
        }
        JSObject r = new JSObject();
        r.put("ok", ok);
        call.resolve(r);
    }

    @PluginMethod
    public void authenticate(final PluginCall call) {
        if (Build.VERSION.SDK_INT < 28) {
            call.reject("unsupported");
            return;
        }
        final String title = call.getString("title", "فتح التطبيق");
        final String sub = call.getString("subtitle", "");
        final String neg = call.getString("negative", "إلغاء");
        final AtomicBoolean done = new AtomicBoolean(false);
        getActivity().runOnUiThread(() -> {
            try {
                Executor ex = getContext().getMainExecutor();
                BiometricPrompt prompt = new BiometricPrompt.Builder(getContext())
                        .setTitle(title)
                        .setSubtitle(sub)
                        .setNegativeButton(neg, ex, (d, w) -> {
                            if (done.compareAndSet(false, true)) {
                                JSObject r = new JSObject();
                                r.put("ok", false);
                                r.put("cancelled", true);
                                call.resolve(r);
                            }
                        })
                        .build();
                prompt.authenticate(new CancellationSignal(), ex, new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        if (done.compareAndSet(false, true)) {
                            JSObject r = new JSObject();
                            r.put("ok", true);
                            call.resolve(r);
                        }
                    }

                    @Override
                    public void onAuthenticationError(int code, CharSequence msg) {
                        if (done.compareAndSet(false, true)) {
                            JSObject r = new JSObject();
                            r.put("ok", false);
                            r.put("code", code);
                            call.resolve(r);
                        }
                    }
                });
            } catch (Exception e) {
                if (done.compareAndSet(false, true)) call.reject("biometric failed: " + e.getMessage());
            }
        });
    }
}
