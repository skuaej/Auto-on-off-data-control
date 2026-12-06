package com.example.hardware

import android.service.notification.NotificationListenerService

/**
 * Minimal NotificationListenerService token required by Android's
 * MediaSessionManager.getActiveSessions() API so LinkSwitch can pause
 * active YouTube playback even while in the background on Android 14-16.
 * Does not read, log, or transmit any notification contents.
 */
class LinkSwitchMediaControlService : NotificationListenerService()
