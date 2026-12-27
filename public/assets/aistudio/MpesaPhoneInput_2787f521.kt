package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Accepts 07.., 01.., 7.., +254.. or 254.. and returns 254XXXXXXXXX, or null if invalid. */
fun normalizeMsisdn(raw: String): String? {
    val digits = raw.filter { it.isDigit() }
    val full = when {
        digits.startsWith("254") -> digits
        digits.startsWith("0") -> "254" + digits.drop(1)
        else -> "254$digits"
    }
    return full.takeIf { it.matches(Regex("254[17]\\d{8}")) }
}

@Composable
fun MpesaStkSection(onSend: (phoneNumber: String) -> Unit) {
    var phone by rememberSaveable { mutableStateOf("") }
    val msisdn = normalizeMsisdn(phone)
    val showError = phone.isNotBlank() && msisdn == null

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = phone,
            onValueChange = { phone = it },
            label = { Text("M-Pesa phone number") },
            placeholder = { Text("2547XXXXXXXX") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            isError = showError,
            supportingText = { if (showError) Text("Enter a valid Kenyan mobile number") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("mpesa_phone_input")
        )
        Button(
            onClick = { msisdn?.let(onSend) },
            enabled = msisdn != null,
            modifier = Modifier.fillMaxWidth().testTag("send_to_stk_button")
        ) { Text("M-Pesa STK Push") }
    }
}

/*
HOW TO WIRE IT IN

1. PayScreen.kt
   - Change the parameter  onSendToStkPush: () -> Unit
     to                    onSendToStkPush: (String) -> Unit
   - Replace the existing STK Push button with:
         MpesaStkSection(onSend = onSendToStkPush)

2. XmarketsApp.kt (where PayScreen is called)
         onSendToStkPush = { phone -> viewModel.sendConversionToStkPush(phone) }
   Keep whatever navigation you already do after it returns true.

3. XmarketsViewModel.kt, in sendConversionToStkPush
   - Signature:  fun sendConversionToStkPush(phoneNumber: String): Boolean
   - Use phoneNumber instead of profile.testMsisdn for "PartyA" and "PhoneNumber".
   - Send "Amount" as a whole number:  kesAmount.roundToInt().coerceAtLeast(1)
     (import kotlin.math.roundToInt; use your own KES variable name)
*/
