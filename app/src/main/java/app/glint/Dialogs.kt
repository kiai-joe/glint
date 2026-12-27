package app.glint

import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Context

/**
 * Framework dialogs and pickers styled to match Glint's light or dark appearance instead of
 * following the phone's system dialog theme.
 */
object Dialogs {
    fun theme(c: Context): Int {
        Prefs.init(c)
        return if (Theme.isLight(c)) R.style.Theme_Glint_Dialog_Light else R.style.Theme_Glint_Dialog
    }

    fun builder(c: Context): AlertDialog.Builder = AlertDialog.Builder(c, theme(c))

    fun timePicker(
        c: Context,
        listener: TimePickerDialog.OnTimeSetListener,
        hourOfDay: Int,
        minute: Int,
        is24HourView: Boolean
    ): TimePickerDialog = TimePickerDialog(c, theme(c), listener, hourOfDay, minute, is24HourView)
}
