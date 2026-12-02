package com.restoqr.app.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import com.restoqr.app.data.TableCode
import com.restoqr.app.ui.account.PhoneSignInScreen
import com.restoqr.app.ui.home.HomeScreen
import com.restoqr.app.ui.points.PointsScreen
import com.restoqr.app.ui.referral.ReferralScreen
import com.restoqr.app.ui.vouchers.VouchersScreen
import com.restoqr.app.ui.membership.MembershipScreen
import com.restoqr.app.ui.menu.MenuScreen
import com.restoqr.app.ui.scan.ScanScreen
import com.restoqr.app.ui.staff.StaffPreviewScreen
import com.restoqr.app.ui.staff.StaffScreen

private object Routes {
    const val HOME = "home"
    const val SCAN = "scan"
    const val MEMBERSHIP = "membership"
    const val SIGN_IN = "sign-in"
    const val POINTS = "points"
    const val VOUCHERS = "vouchers"
    const val INVITE = "invite"
    const val STAFF = "staff"
    const val STAFF_PREVIEW = "staff-preview"
    const val TABLE = "table/{restaurantId}/{tableId}"
    fun table(code: TableCode) = "table/${code.restaurantId}/${code.tableId}"
}

@Composable
fun AppNavHost() {
    val nav = rememberNavController()

    NavHost(navController = nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                onScan = { nav.navigate(Routes.SCAN) },
                onMembership = { nav.navigate(Routes.MEMBERSHIP) },
                onStaff = { nav.navigate(Routes.STAFF) },
                onStaffPreview = { nav.navigate(Routes.STAFF_PREVIEW) },
                onSignIn = { nav.navigate(Routes.SIGN_IN) },
                onPoints = { nav.navigate(Routes.POINTS) },
                onVouchers = { nav.navigate(Routes.VOUCHERS) },
                onInvite = { nav.navigate(Routes.INVITE) },
            )
        }

        composable(Routes.INVITE) {
            ReferralScreen(
                onBack = { nav.popBackStack() },
                onSignIn = { nav.navigate(Routes.SIGN_IN) },
            )
        }

        composable(Routes.VOUCHERS) {
            VouchersScreen(
                onBack = { nav.popBackStack() },
                onSignIn = { nav.navigate(Routes.SIGN_IN) },
            )
        }

        composable(Routes.POINTS) {
            PointsScreen(
                onBack = { nav.popBackStack() },
                onSignIn = { nav.navigate(Routes.SIGN_IN) },
            )
        }

        composable(Routes.SCAN) {
            ScanScreen(
                onBack = { nav.popBackStack() },
                onTableScanned = { code ->
                    nav.navigate(Routes.table(code)) { popUpTo(Routes.SCAN) { inclusive = true } }
                },
            )
        }

        composable(
            route = Routes.TABLE,
            arguments = listOf(
                navArgument("restaurantId") { type = NavType.StringType },
                navArgument("tableId") { type = NavType.StringType },
            ),
            deepLinks = listOf(
                navDeepLink { uriPattern = "${TableCode.SCHEME}://${TableCode.HOST}/{restaurantId}/{tableId}" }
            ),
        ) { entry ->
            val args = requireNotNull(entry.arguments)
            MenuScreen(
                restaurantId = requireNotNull(args.getString("restaurantId")),
                tableId = requireNotNull(args.getString("tableId")),
                onBack = { if (!nav.popBackStack()) nav.navigate(Routes.HOME) },
                onMembership = { nav.navigate(Routes.MEMBERSHIP) },
            )
        }

        composable(Routes.MEMBERSHIP) {
            MembershipScreen(
                onBack = { nav.popBackStack() },
                onSignIn = { nav.navigate(Routes.SIGN_IN) },
            )
        }

        composable(Routes.SIGN_IN) {
            PhoneSignInScreen(
                onBack = { nav.popBackStack() },
                onSignedIn = { nav.popBackStack() },
            )
        }

        composable(Routes.STAFF) {
            StaffScreen(onBack = { nav.popBackStack() })
        }

        composable(Routes.STAFF_PREVIEW) {
            StaffPreviewScreen(onBack = { nav.popBackStack() })
        }
    }
}
