package com.safaricom.daraja

import android.util.Base64
import okhttp3.*
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.Date

interface DarajaCallback {
    fun onSuccess(message: String)
    fun onError(error: String)
}

class DarajaClient(
    private val consumerKey: String,
    private val consumerSecret: String,
    private val businessShortCode: String,
    private val passkey: String,
    private val callbackUrl: String,
    private val isSandbox: Boolean = true
) {
    private val client = OkHttpClient()
    private val baseUrl = if (isSandbox) "https://sandbox.safaricom.co.ke" else "https://api.safaricom.co.ke"

    fun initiatePayment(phoneNumber: String, amount: String, callback: DarajaCallback) {
        getAccessToken(object : DarajaCallback {
            override fun onSuccess(message: String) {
                val token = message
                val timestamp = getTimestamp()
                val password = generatePassword(businessShortCode, passkey, timestamp)

                val json = JSONObject().apply {
                    put("BusinessShortCode", businessShortCode)
                    put("Password", password)
                    put("Timestamp", timestamp)
                    put("TransactionType", "CustomerPayBillOnline")
                    put("Amount", amount)
                    put("PartyA", phoneNumber)
                    put("PartyB", businessShortCode)
                    put("PhoneNumber", phoneNumber)
                    put("CallBackURL", callbackUrl)
                    put("AccountReference", "ECommerceApp")
                    put("TransactionDesc", "Payment for order")
                }

                val request = Request.Builder()
                    .url("$baseUrl/mpesa/stkpush/v1/processrequest")
                    .addHeader("Authorization", "Bearer $token")
                    .post(json.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                client.newCall(request).enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        callback.onError("STK Push failed: ${e.message}")
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val body = response.body?.string().orEmpty()
                        if (response.isSuccessful) {
                            callback.onSuccess(body)
                        } else {
                            callback.onError("STK Push error: ${response.code} $body")
                        }
                    }
                })
            }

            override fun onError(error: String) {
                callback.onError(error)
            }
        })
    }

    private fun getAccessToken(callback: DarajaCallback) {
        val credentials = "$consumerKey:$consumerSecret"
        val encoded = Base64.encodeToString(credentials.toByteArray(), Base64.NO_WRAP)

        val request = Request.Builder()
            .url("$baseUrl/oauth/v1/generate?grant_type=client_credentials")
            .addHeader("Authorization", "Basic $encoded")
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback.onError("Token fetch failed: ${e.message}")
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    callback.onError("Token error: ${response.code} $body")
                    return
                }
                val token = JSONObject(body).optString("access_token", "")
                if (token.isBlank()) {
                    callback.onError("Token missing in response: $body")
                } else {
                    callback.onSuccess(token)
                }
            }
        })
    }

    private fun getTimestamp(): String {
        val sdf = SimpleDateFormat("yyyyMMddHHmmss", Locale.getDefault())
        return sdf.format(Date())
    }

    private fun generatePassword(shortCode: String, passkey: String, timestamp: String): String {
        val raw = shortCode + passkey + timestamp
        return Base64.encodeToString(raw.toByteArray(), Base64.NO_WRAP)
    }
}
