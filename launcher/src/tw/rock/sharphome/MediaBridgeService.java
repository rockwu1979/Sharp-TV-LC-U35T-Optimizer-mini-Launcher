package tw.rock.sharphome;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Lightweight NotificationListenerService solely used to authorize
 * MediaSessionManager.getActiveSessions() on Android TV 6.0.1 (non-root)
 * so SharpHome can display & control active Spotify / SmartTube playback.
 */
public class MediaBridgeService extends NotificationListenerService {
    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
    }
}
