package com.egglytics.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.egglytics.data.repository.SessionState
import com.egglytics.data.repository.WriteConfirmations
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect

@Composable
internal fun EgglyticsApp(
    confirmations: WriteConfirmations,
    sessionViewModel: SessionViewModel = viewModel(),
    eggStock: EggStockViewModel = viewModel(),
    homeViewModel: HomeViewModel = viewModel(),
    harvestViewModel: HarvestViewModel = viewModel(),
    saleViewModel: SaleViewModel = viewModel(),
    feedViewModel: FeedViewModel = viewModel(),
    expensesViewModel: ExpensesViewModel = viewModel(),
    cashViewModel: CashViewModel = viewModel(),
    countsAndOpeningViewModel: CountsAndOpeningViewModel = viewModel(),
) {
    val sessionUi by sessionViewModel.uiState.collectAsStateWithLifecycle()
    val session = sessionUi.sessionState
    val uid = (session as? SessionState.Authenticated)?.uid
    SideEffect { confirmations.bind(uid) }

    LaunchedEffect(session) {
        homeViewModel.syncSession(session)
        harvestViewModel.syncSession(session)
        saleViewModel.syncSession(session)
        feedViewModel.syncSession(session)
        expensesViewModel.syncSession(session)
        cashViewModel.syncSession(session)
        countsAndOpeningViewModel.syncSession(session)
    }

    when (session) {
        is SessionState.Unauthenticated,
        is SessionState.Rejected,
        -> {
            LoginScreen(
                email = sessionUi.email,
                password = sessionUi.password,
                isLoading = sessionUi.isLoading,
                rejectionMessage = (session as? SessionState.Rejected)?.message,
                onEmailChange = sessionViewModel::onEmailChange,
                onPasswordChange = sessionViewModel::onPasswordChange,
                onSignIn = sessionViewModel::signIn,
            )
        }

        is SessionState.Authenticated -> {
            val back = if (sessionUi.destination == AppDestination.SETTINGS) sessionViewModel::leaveSettings else sessionViewModel::navigateHome
            BackHandler(enabled = sessionUi.destination != AppDestination.HOME, onBack = back)
            LaunchedEffect(session.uid) { sessionViewModel.trackPriceDate() }
            val stock by eggStock.stock.collectAsStateWithLifecycle(EggStockState())
            when (sessionUi.destination) {
                AppDestination.PROFILE -> ProfileRoute(session, back, sessionViewModel::updateProfileName, sessionViewModel::signOut)
                AppDestination.SETTINGS -> PaymentSettingsRoute(session, back)
                AppDestination.HOME -> HomeRoute(
                    session,
                    homeViewModel,
                    stock,
                    sessionUi,
                    sessionViewModel::navigateTo,
                    sessionViewModel::signOut,
                    sessionViewModel::editPrice,
                    sessionViewModel::savePrice,
                    sessionViewModel::dismissPriceEditor,
                )

                AppDestination.HARVESTS -> HarvestRoute(
                    session,
                    harvestViewModel,
                    stock, eggStock.repository,
                    sessionViewModel::navigateHome,
                )

                AppDestination.RECEIVABLES, AppDestination.SALES -> SaleRoute(
                    session,
                    saleViewModel,
                    stock.available,
                    sessionUi.destination == AppDestination.RECEIVABLES,
                    sessionUi.catalog,
                    { sessionViewModel.navigateTo(AppDestination.SETTINGS) },
                    sessionViewModel::navigateHome,
                )

                AppDestination.FEED -> FeedRoute(
                    session,
                    feedViewModel,
                    sessionViewModel::navigateHome,
                )

                AppDestination.EXPENSES -> ExpensesRoute(
                    session,
                    expensesViewModel,
                    sessionViewModel::navigateHome,
                )

                AppDestination.CASH -> CashRoute(
                    session,
                    cashViewModel,
                    sessionViewModel::navigateHome,
                )

                AppDestination.COUNTS -> CountsAndOpeningRoute(
                    session,
                    countsAndOpeningViewModel,
                    sessionViewModel::navigateHome,
                )
            }
        }
    }
    val messages by confirmations.pending.collectAsStateWithLifecycle()
    messages.firstOrNull { it.uid == uid || (uid == null && it.accountDeleted) }?.let { event ->
        val dismiss = { confirmations.acknowledge(event.id) }
        AlertDialog(
            onDismissRequest = dismiss,
            shape = panelShape,
            title = { Text("Operación confirmada") },
            text = { Text(event.message) },
            confirmButton = { Button(onClick = dismiss) { Text("Entendido") } },
        )
    }
}
