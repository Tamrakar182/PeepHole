package np.com.manjultamrakar.peephole.flutter;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import io.flutter.embedding.engine.plugins.FlutterPlugin;
import io.flutter.plugin.common.BasicMessageChannel;
import io.flutter.plugin.common.BinaryMessenger;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;
import io.flutter.plugin.common.StringCodec;

import np.com.manjultamrakar.peephole.Peephole;
import np.com.manjultamrakar.peephole.capture.BridgeCapture;

public final class PeepholeFlutterPlugin implements FlutterPlugin, MethodChannel.MethodCallHandler {
    private Context context;
    private MethodChannel control;
    private BasicMessageChannel<String> events;

    @Override
    public void onAttachedToEngine(@NonNull FlutterPluginBinding binding) {
        context = binding.getApplicationContext();
        BinaryMessenger messenger = binding.getBinaryMessenger();
        control = new MethodChannel(messenger, "peephole_flutter");
        control.setMethodCallHandler(this);
        if (!isIncluded()) return;
        events = new BasicMessageChannel<>(messenger, "peephole_flutter/events", StringCodec.INSTANCE, messenger.makeBackgroundTaskQueue());
        events.setMessageHandler((line, reply) -> {
            if (line != null) Inspector.emit(line);
            reply.reply(null);
        });
    }

    @Override
    public void onDetachedFromEngine(@NonNull FlutterPluginBinding binding) {
        control.setMethodCallHandler(null);
        if (events != null) events.setMessageHandler(null);
    }

    @Override
    public void onMethodCall(@NonNull MethodCall call, @NonNull MethodChannel.Result result) {
        if (!call.method.equals("start")) {
            result.notImplemented();
        } else if (!isIncluded()) {
            result.error("not_included", "This build doesn't contain np.com.manjultamrakar:peephole-core", null);
        } else {
            Inspector.start(context, call.argument("options"));
            result.success(null);
        }
    }

    private static boolean isIncluded() {
        try {
            Class.forName("np.com.manjultamrakar.peephole.capture.BridgeCapture");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static final class Inspector {
        static void start(Context context, @Nullable String options) {
            Peephole.init(context, BridgeCapture.INSTANCE.config(options == null ? "{}" : options));
        }

        static void emit(String line) {
            BridgeCapture.INSTANCE.emit(line);
        }
    }
}
