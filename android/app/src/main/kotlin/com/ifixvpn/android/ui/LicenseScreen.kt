package com.ifixvpn.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LicenseScreen(state: UiState, onActivate: (String) -> Unit, onTrial: () -> Unit, onBuy: () -> Unit) {
    var key by rememberSaveable { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Shield, null, tint = Ix.c.primary, modifier = Modifier.size(34.dp))
            Text("IFIXVPN", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Ix.c.text)
        }
        Spacer(Modifier.height(10.dp))
        Text("برای شروع، کد لایسنس خود را وارد کنید", color = Ix.c.muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))

        OutlinedTextField(
            value = key,
            onValueChange = { key = it.uppercase().filter { c -> c.isLetterOrDigit() || c == '-' } },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("کد لایسنس") },
            placeholder = { Text("XXXX-XXXX-XXXX-XXXX") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            shape = RoundedCornerShape(14.dp),
            isError = state.error.isNotEmpty(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Ix.c.primary, unfocusedBorderColor = Ix.c.border,
                focusedContainerColor = Ix.c.surface, unfocusedContainerColor = Ix.c.surface,
                focusedTextColor = Ix.c.text, unfocusedTextColor = Ix.c.text,
                focusedLabelColor = Ix.c.primary, unfocusedLabelColor = Ix.c.muted,
                cursorColor = Ix.c.primary, errorBorderColor = Ix.c.error,
            ),
        )

        if (state.error.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(state.error, color = Ix.c.error, textAlign = TextAlign.Center, fontSize = 13.sp)
        }

        Spacer(Modifier.height(20.dp))
        IxButton("فعال‌سازی", onClick = { onActivate(key) }, busy = state.busy)

        Spacer(Modifier.height(14.dp))
        IxGhostButton("دریافت تست رایگان ۱ ماهه", onClick = onTrial)

        Spacer(Modifier.height(28.dp))
        Text("لایسنس ندارید؟", color = Ix.c.muted, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        IxGhostButton("خرید لایسنس از وب‌سایت", onClick = onBuy, icon = Icons.Rounded.ShoppingCart)
        Spacer(Modifier.fillMaxWidth())
    }
}
