package com.example.pogoda

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.pogoda.location.LocationHelper
import com.example.pogoda.location.LocationResult
import com.example.pogoda.network.NetworkMonitor
import com.example.pogoda.notifications.WeatherNotificationHelper
import com.example.pogoda.ui.theme.PogodaTheme
import com.example.pogoda.work.WeatherWorkScheduler
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PogodaTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    MainScreen(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

@Composable
fun MainScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val networkMonitor = remember(context) { NetworkMonitor(context) }
    val isOnline by networkMonitor.isOnlineFlow.collectAsStateWithLifecycle(
        initialValue = networkMonitor.isCurrentlyOnline()
    )

    val prefs = remember(context) {
        context.getSharedPreferences("weather_prefs", Context.MODE_PRIVATE)
    }

    var city by rememberSaveable {
        val savedCity = prefs.getString("LAST_CITY", "") ?: ""
        mutableStateOf(savedCity)
    }
    var errorMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var locationErrorMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var isNavigating by remember { mutableStateOf(false) }
    var isFetchingLocation by remember { mutableStateOf(false) }
    var showLocationRationale by rememberSaveable { mutableStateOf(false) }
    var showNotificationRationale by rememberSaveable { mutableStateOf(false) }
    var notificationsEnabled by remember {
        mutableStateOf(
            prefs.getBoolean(WeatherNotificationHelper.PREFS_KEY_ENABLED, false)
        )
    }
    var notificationsAllowed by remember {
        mutableStateOf(WeatherNotificationHelper.canPostNotifications(context))
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val allowed = WeatherNotificationHelper.canPostNotifications(context)
                notificationsAllowed = allowed
                if (allowed) {
                    prefs.edit()
                        .putBoolean(WeatherNotificationHelper.PREFS_KEY_ASKED, false)
                        .apply()
                    if (prefs.getBoolean(WeatherNotificationHelper.PREFS_KEY_ENABLED, false)) {
                        WeatherWorkScheduler.schedulePeriodicWeatherCheck(context)
                    }
                } else {
                    WeatherWorkScheduler.cancelPeriodicWeatherCheck(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val notifEnabledMsg = stringResource(R.string.notifications_enabled_toast)
    val notifDeniedMsg = stringResource(R.string.notifications_denied_toast)
    val notifDisabledSystemMsg = stringResource(R.string.notifications_disabled_system_toast)
    val testNotificationTitle = stringResource(R.string.notification_test_title)
    val testNotificationText = stringResource(R.string.notification_test_text)
    val bgTestQueuedMsg = stringResource(R.string.background_test_queued_toast)

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val allowed = WeatherNotificationHelper.canPostNotifications(context)
            notificationsAllowed = allowed
            notificationsEnabled = allowed
            prefs.edit()
                .putBoolean(WeatherNotificationHelper.PREFS_KEY_ENABLED, allowed)
                .putBoolean(WeatherNotificationHelper.PREFS_KEY_ASKED, false)
                .apply()
            if (allowed) {
                WeatherWorkScheduler.schedulePeriodicWeatherCheck(context)
            } else {
                WeatherWorkScheduler.cancelPeriodicWeatherCheck(context)
            }
            val msg = if (allowed) notifEnabledMsg else notifDisabledSystemMsg
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        } else {
            notificationsAllowed = false
            notificationsEnabled = false
            prefs.edit()
                .putBoolean(WeatherNotificationHelper.PREFS_KEY_ENABLED, false)
                .putBoolean(WeatherNotificationHelper.PREFS_KEY_ASKED, true)
                .apply()
            WeatherWorkScheduler.cancelPeriodicWeatherCheck(context)
            Toast.makeText(context, notifDeniedMsg, Toast.LENGTH_SHORT).show()
        }
    }

    val coroutineScope = rememberCoroutineScope()
    val locationHelper = remember(context) { LocationHelper(context) }

    val locationPermissions = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    val locationPreciseMsg = stringResource(R.string.location_granted_precise)
    val locationApproxMsg = stringResource(R.string.location_granted_approx)
    val locationDeniedMsg = stringResource(R.string.location_denied_toast)
    val locationDisabledMsg = stringResource(R.string.location_services_disabled)
    val locationUnavailableMsg = stringResource(R.string.location_unavailable)
    val locationOfflineMsg = stringResource(R.string.location_offline)

    val weatherLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isNavigating = false
        if (result.resultCode == Activity.RESULT_CANCELED) {
            val returnedError = result.data?.getStringExtra("ERROR_MESSAGE")
            if (!returnedError.isNullOrEmpty()) {
                errorMessage = returnedError
            }
        }
    }

    fun fetchLocationAndOpenWeather() {
        if (!isOnline) {
            locationErrorMessage = locationOfflineMsg
            return
        }
        if (isFetchingLocation || isNavigating) return

        isFetchingLocation = true
        errorMessage = null
        locationErrorMessage = null

        coroutineScope.launch {
            val result = locationHelper.getCurrentLocation()
            isFetchingLocation = false

            when (result) {
                is LocationResult.Success -> {
                    isNavigating = true
                    val intent = Intent(context, WeatherActivity::class.java).apply {
                        putExtra("LATITUDE", result.latitude)
                        putExtra("LONGITUDE", result.longitude)
                    }
                    weatherLauncher.launch(intent)
                }
                LocationResult.ServicesDisabled -> {
                    locationErrorMessage = locationDisabledMsg
                }
                LocationResult.Unavailable -> {
                    locationErrorMessage = locationUnavailableMsg
                }
                LocationResult.PermissionMissing -> {
                    locationErrorMessage = locationDeniedMsg
                }
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true

        if (fineGranted || coarseGranted) {
            prefs.edit().putBoolean("LOCATION_PERMISSION_ASKED", false).apply()
            val msg = if (fineGranted) locationPreciseMsg else locationApproxMsg
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            fetchLocationAndOpenWeather()
        } else {
            prefs.edit().putBoolean("LOCATION_PERMISSION_ASKED", true).apply()
            Toast.makeText(context, locationDeniedMsg, Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!isOnline) {
            OfflineBanner(text = stringResource(R.string.offline_banner_main))
        } else if (locationErrorMessage != null) {
            OfflineBanner(text = locationErrorMessage!!)
        }

        Text(
            text = "Aktualna pogoda",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )

        OutlinedTextField(
            value = city,
            onValueChange = {
                city = it
                errorMessage = null
            },
            label = { Text("Miasto") },
            singleLine = true,
            isError = errorMessage != null,
            supportingText = {
                if (errorMessage != null) {
                    Text(
                        text = errorMessage!!,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                focusedLabelColor = MaterialTheme.colorScheme.primary
            )
        )

        Button(
            onClick = {
                val trimmedCity = city.trim()
                if (trimmedCity.isNotEmpty() && isOnline && !isNavigating) {
                    locationErrorMessage = null
                    isNavigating = true
                    errorMessage = null
                    val intent = Intent(context, WeatherActivity::class.java).apply {
                        putExtra("CITY_NAME", trimmedCity)
                    }
                    weatherLauncher.launch(intent)
                }
            },
            enabled = city.trim().isNotEmpty() && isOnline,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Text(
                text = "Sprawdź pogodę",
                style = MaterialTheme.typography.titleMedium
            )
        }

        OutlinedButton(
            onClick = {
                val hasFine = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val hasCoarse = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED

                if (hasFine || hasCoarse) {
                    prefs.edit().putBoolean("LOCATION_PERMISSION_ASKED", false).apply()
                    fetchLocationAndOpenWeather()
                    return@OutlinedButton
                }

                val activity = context.findActivity()
                val shouldShowRationale = activity != null && (
                        ActivityCompat.shouldShowRequestPermissionRationale(
                            activity,
                            Manifest.permission.ACCESS_FINE_LOCATION
                        ) ||
                                ActivityCompat.shouldShowRequestPermissionRationale(
                                    activity,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                        )
                val askedBefore = prefs.getBoolean("LOCATION_PERMISSION_ASKED", false)

                when {
                    shouldShowRationale -> {
                        showLocationRationale = true
                    }
                    askedBefore -> {
                        openAppSettings(context)
                    }
                    else -> {
                        locationPermissionLauncher.launch(locationPermissions)
                    }
                }
            },
            enabled = isOnline && !isFetchingLocation,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.primary
            )
        ) {
            if (isFetchingLocation) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.location_fetching),
                    style = MaterialTheme.typography.titleMedium
                )
            } else {
                Text(
                    text = stringResource(R.string.weather_in_my_location),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 4.dp),
            color = MaterialTheme.colorScheme.outlineVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.notifications_toggle_label),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            )
            Switch(
                checked = notificationsEnabled && notificationsAllowed,
                onCheckedChange = { wantEnabled ->
                    if (!wantEnabled) {
                        notificationsEnabled = false
                        prefs.edit()
                            .putBoolean(WeatherNotificationHelper.PREFS_KEY_ENABLED, false)
                            .apply()
                        WeatherWorkScheduler.cancelPeriodicWeatherCheck(context)
                        return@Switch
                    }

                    val hasPostPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                    } else {
                        true
                    }

                    if (hasPostPermission) {
                        val allowed = WeatherNotificationHelper.canPostNotifications(context)
                        notificationsAllowed = allowed
                        if (allowed) {
                            notificationsEnabled = true
                            prefs.edit()
                                .putBoolean(WeatherNotificationHelper.PREFS_KEY_ENABLED, true)
                                .putBoolean(WeatherNotificationHelper.PREFS_KEY_ASKED, false)
                                .apply()
                            WeatherWorkScheduler.schedulePeriodicWeatherCheck(context)
                            Toast.makeText(context, notifEnabledMsg, Toast.LENGTH_SHORT).show()
                        } else {
                            notificationsEnabled = false
                            prefs.edit()
                                .putBoolean(WeatherNotificationHelper.PREFS_KEY_ENABLED, false)
                                .apply()
                            WeatherWorkScheduler.cancelPeriodicWeatherCheck(context)
                            Toast.makeText(context, notifDisabledSystemMsg, Toast.LENGTH_LONG).show()
                            openNotificationSettings(context)
                        }
                        return@Switch
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val activity = context.findActivity()
                        val shouldShowRationale = activity != null &&
                                ActivityCompat.shouldShowRequestPermissionRationale(
                                    activity,
                                    Manifest.permission.POST_NOTIFICATIONS
                                )
                        val askedBefore = prefs.getBoolean(
                            WeatherNotificationHelper.PREFS_KEY_ASKED,
                            false
                        )

                        when {
                            shouldShowRationale -> {
                                showNotificationRationale = true
                            }
                            askedBefore -> {
                                openNotificationSettings(context)
                            }
                            else -> {
                                notificationPermissionLauncher.launch(
                                    Manifest.permission.POST_NOTIFICATIONS
                                )
                            }
                        }
                    }
                }
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            TextButton(
                onClick = {
                    val sent = WeatherNotificationHelper.showWeatherNotification(
                        context = context,
                        title = testNotificationTitle,
                        text = testNotificationText
                    )
                    if (!sent) {
                        notificationsAllowed = false
                        Toast.makeText(context, notifDisabledSystemMsg, Toast.LENGTH_LONG).show()
                    }
                }
            ) {
                Text(text = stringResource(R.string.notifications_test_button))
            }

            TextButton(
                onClick = {
                    WeatherWorkScheduler.runOneTimeWeatherCheck(context)
                    Toast.makeText(context, bgTestQueuedMsg, Toast.LENGTH_SHORT).show()
                }
            ) {
                Text(text = stringResource(R.string.background_test_button))
            }
        }
    }

    if (showLocationRationale) {
        AlertDialog(
            onDismissRequest = { showLocationRationale = false },
            title = {
                Text(text = stringResource(R.string.location_rationale_title))
            },
            text = {
                Text(text = stringResource(R.string.location_rationale_message))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLocationRationale = false
                        locationPermissionLauncher.launch(locationPermissions)
                    }
                ) {
                    Text(text = stringResource(R.string.location_rationale_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLocationRationale = false }) {
                    Text(text = stringResource(R.string.location_rationale_cancel))
                }
            }
        )
    }

    if (showNotificationRationale) {
        AlertDialog(
            onDismissRequest = { showNotificationRationale = false },
            title = {
                Text(text = stringResource(R.string.notifications_rationale_title))
            },
            text = {
                Text(text = stringResource(R.string.notifications_rationale_message))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNotificationRationale = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(
                                Manifest.permission.POST_NOTIFICATIONS
                            )
                        }
                    }
                ) {
                    Text(text = stringResource(R.string.notifications_rationale_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showNotificationRationale = false }) {
                    Text(text = stringResource(R.string.notifications_rationale_cancel))
                }
            }
        )
    }
}

@Composable
fun OfflineBanner(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onErrorContainer
        )
    }
}

private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    )
    context.startActivity(intent)
}

private fun Context.findActivity(): Activity? {
    var current = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun openNotificationSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    } else {
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
    }
    context.startActivity(intent)
}
