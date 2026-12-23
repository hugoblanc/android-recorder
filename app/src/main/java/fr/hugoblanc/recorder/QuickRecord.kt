package fr.hugoblanc.recorder

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.View
import android.widget.RemoteViews

/** Quick Settings tile: starts or stops a recording from anywhere. */
class RecordTile : TileService() {
    override fun onStartListening() = show(RecorderService.state.value is RecorderState.Recording)

    override fun onClick() {
        if (RecorderService.state.value is RecorderState.Recording) {
            RecorderService.stop(this)
            show(false)
        } else {
            // Android only gives the microphone to a visible app, so go through an activity.
            startActivityAndCollapse(QuickRecordActivity.open(this))
        }
    }

    private fun show(recording: Boolean) {
        qsTile?.apply {
            state = if (recording) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            subtitle = if (recording) "Arrêter" else "Démarrer"
            updateTile()
        }
    }
}

/** Home screen widget: starts a recording in one tap, then shows its duration and stops it. */
class RecordWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        manager.updateAppWidget(ids, views(context))
    }

    companion object {
        /** To call whenever the state of the recorder changes. */
        fun refresh(context: Context) {
            AppWidgetManager.getInstance(context)
                .updateAppWidget(ComponentName(context, RecordWidget::class.java), views(context))
        }

        private fun views(context: Context): RemoteViews {
            val recording = RecorderService.state.value as? RecorderState.Recording
            return RemoteViews(context.packageName, R.layout.widget_record).apply {
                val whenIdle = if (recording == null) View.VISIBLE else View.GONE
                val whenRecording = if (recording == null) View.GONE else View.VISIBLE
                setInt(
                    android.R.id.background,
                    "setBackgroundResource",
                    if (recording == null) R.drawable.widget_background else R.drawable.widget_background_recording,
                )
                setImageViewResource(
                    R.id.widget_button,
                    if (recording == null) R.drawable.widget_start else R.drawable.widget_stop,
                )
                setViewVisibility(R.id.widget_label, whenIdle)
                setViewVisibility(R.id.widget_time, whenRecording)
                setViewVisibility(R.id.widget_wave, if (recording?.silenced == true) View.GONE else whenRecording)
                setTextViewText(
                    R.id.widget_status,
                    when {
                        recording == null -> context.getString(R.string.widget_ready)
                        recording.silenced -> "Micro coupé"
                        else -> "En cours"
                    },
                )
                setChronometer(R.id.widget_time, recording?.startedAt ?: 0, null, recording != null)
                setContentDescription(
                    android.R.id.background,
                    if (recording == null) "Démarrer un enregistrement" else "Arrêter l'enregistrement",
                )
                setOnClickPendingIntent(
                    android.R.id.background,
                    if (recording == null) QuickRecordActivity.open(context) else RecorderService.stopIntent(context),
                )
            }
        }
    }
}

/** Not exported: another app must not be able to start a recording. */
class QuickRecordActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Without the permission, the main screen opens and its button asks for it.
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            RecorderService.start(this)
        }
        // A new task, to land on the home screen whatever was open before.
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        finish()
    }

    companion object {
        fun open(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, QuickRecordActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
