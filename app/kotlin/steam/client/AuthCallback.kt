package steam.client


fun interface AuthCallback {
    fun onAuthResult(result: AuthResult)
}
