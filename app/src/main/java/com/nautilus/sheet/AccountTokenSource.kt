package com.nautilus.sheet

import android.accounts.Account
import android.content.Context
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import java.io.IOException

/**
 * 이 앱이 직접 만든 파일만 보고 쓰는 권한.
 * 드라이브의 다른 파일은 앱에서 보이지도 않는다.
 */
const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"

/** 로그인한 Google 계정으로 토큰을 받는다. */
class AccountTokenSource(context: Context, private val account: Account) : TokenSource {

    private val appContext = context.applicationContext

    override fun token(): String = try {
        GoogleAuthUtil.getToken(appContext, account, "oauth2:$DRIVE_FILE_SCOPE")
    } catch (e: UserRecoverableAuthException) {
        throw IOException("Google 권한이 필요합니다. 설정에서 로그아웃한 뒤 다시 로그인하세요.", e)
    }

    override fun invalidate(token: String) {
        GoogleAuthUtil.clearToken(appContext, token)
    }
}
