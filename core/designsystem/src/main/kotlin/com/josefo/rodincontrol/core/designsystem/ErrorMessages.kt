package com.josefo.rodincontrol.core.designsystem

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.josefo.rodincontrol.core.common.AppError
import com.josefo.rodincontrol.core.common.ErrorCode

@StringRes
fun ErrorCode.messageRes(): Int = when (this) {
    ErrorCode.ROOT_UNAVAILABLE -> R.string.error_root_unavailable
    ErrorCode.ROOT_DENIED -> R.string.error_root_denied
    ErrorCode.SCRIPT_INSTALL_FAILED -> R.string.error_script_install_failed
    ErrorCode.DEVICE_UNSUPPORTED -> R.string.error_device_unsupported
    ErrorCode.INVALID_PROFILE -> R.string.error_invalid_profile
    ErrorCode.INVALID_GOVERNOR -> R.string.error_invalid_governor
    ErrorCode.INVALID_FREQUENCY -> R.string.error_invalid_frequency
    ErrorCode.INVALID_OPP -> R.string.error_invalid_opp
    ErrorCode.COMMAND_FAILED -> R.string.error_command_failed
    ErrorCode.TIMEOUT -> R.string.error_timeout
    ErrorCode.STORAGE_ERROR -> R.string.error_storage
    ErrorCode.UNKNOWN -> R.string.error_unknown
}

@Composable
fun errorCodeMessage(code: ErrorCode): String = stringResource(code.messageRes())

@Composable
fun AppError.userMessage(): String = errorCodeMessage(code)

fun AppError.userMessage(context: Context): String = context.getString(code.messageRes())
