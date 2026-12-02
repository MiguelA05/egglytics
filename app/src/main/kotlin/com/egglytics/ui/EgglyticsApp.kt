package com.egglytics.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.egglytics.data.repository.SessionState

@Composable
internal fun EgglyticsApp(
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

                AppDestination.SALES -> SaleRoute(
                    session,
                    saleViewModel,
                    stock.available,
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
}
