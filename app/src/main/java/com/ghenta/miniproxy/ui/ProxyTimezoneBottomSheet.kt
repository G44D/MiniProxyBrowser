package com.ghenta.miniproxy.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.ghenta.miniproxy.R
import com.ghenta.miniproxy.browser.TimezoneSpoofer
import com.ghenta.miniproxy.databinding.BottomSheetProxyTimezoneBinding
import com.ghenta.miniproxy.proxy.ProxyConfigData
import com.ghenta.miniproxy.proxy.ProxyTester
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.launch

class ProxyTimezoneBottomSheet : BottomSheetDialogFragment() {

    interface Listener {
        fun onApplyProxy(rawProxyUrl: String, config: ProxyConfigData)
        fun onDisableProxy()
        fun onApplyTimezone(timezoneId: String?)
    }

    private var _binding: BottomSheetProxyTimezoneBinding? = null
    private val binding get() = _binding!!

    private val tzSpoofer = TimezoneSpoofer()
    private var detectedTimezoneId: String? = null

    private val presetMap = mapOf(
        R.id.chipTzSystem to "",
        R.id.chipTzNewYork to "America/New_York",
        R.id.chipTzLosAngeles to "America/Los_Angeles",
        R.id.chipTzLondon to "Europe/London",
        R.id.chipTzTokyo to "Asia/Tokyo",
        R.id.chipTzSingapore to "Asia/Singapore",
        R.id.chipTzShanghai to "Asia/Shanghai",
        R.id.chipTzUtc to "UTC"
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetProxyTimezoneBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val currentProxy = arguments?.getString(ARG_PROXY_URL).orEmpty()
        val isProxyActive = arguments?.getBoolean(ARG_PROXY_ACTIVE, false) ?: false
        val currentTz = arguments?.getString(ARG_TIMEZONE).orEmpty()

        binding.etProxyUrl.setText(currentProxy)
        binding.btnDisableProxy.visibility = if (isProxyActive) View.VISIBLE else View.GONE

        binding.etTimezone.setText(currentTz)
        selectMatchingChip(currentTz)

        binding.chipGroupTimezones.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val tz = presetMap[checkedId] ?: return@setOnCheckedStateChangeListener
            binding.etTimezone.setText(tz)
            binding.tilTimezone.error = null
        }

        binding.btnTestIp.setOnClickListener {
            runIpCheck()
        }

        binding.btnApplyProxy.setOnClickListener {
            val raw = binding.etProxyUrl.text?.toString().orEmpty().trim()
            val parsed = ProxyConfigData.parse(raw)
            parsed.onSuccess { config ->
                binding.tilProxy.error = null
                (activity as? Listener)?.onApplyProxy(raw, config)
                dismiss()
            }.onFailure { err ->
                binding.tilProxy.error = err.message ?: "Invalid proxy format"
            }
        }

        binding.btnDisableProxy.setOnClickListener {
            (activity as? Listener)?.onDisableProxy()
            dismiss()
        }

        binding.btnUseDetectedTz.setOnClickListener {
            val tz = detectedTimezoneId ?: return@setOnClickListener
            binding.etTimezone.setText(tz)
            selectMatchingChip(tz)
            (activity as? Listener)?.onApplyTimezone(tz)
            Toast.makeText(requireContext(), "Timezone set to $tz", Toast.LENGTH_SHORT).show()
        }

        binding.btnApplyTimezone.setOnClickListener {
            val tzInput = binding.etTimezone.text?.toString()?.trim().orEmpty()
            if (tzInput.isEmpty() || tzInput.equals("SYSTEM", ignoreCase = true)) {
                binding.tilTimezone.error = null
                (activity as? Listener)?.onApplyTimezone(null)
                dismiss()
                return@setOnClickListener
            }

            if (!tzSpoofer.isValidTimezone(tzInput)) {
                binding.tilTimezone.error = "Invalid IANA timezone (e.g. Asia/Tokyo)"
                return@setOnClickListener
            }

            binding.tilTimezone.error = null
            (activity as? Listener)?.onApplyTimezone(tzInput)
            dismiss()
        }
    }

    private fun runIpCheck() {
        val raw = binding.etProxyUrl.text?.toString().orEmpty().trim()
        val config: ProxyConfigData? = if (raw.isEmpty()) {
            null
        } else {
            val parsed = ProxyConfigData.parse(raw)
            if (parsed.isFailure) {
                binding.tilProxy.error = parsed.exceptionOrNull()?.message ?: "Invalid proxy format"
                return
            }
            binding.tilProxy.error = null
            parsed.getOrNull()
        }

        binding.cardIpResult.visibility = View.VISIBLE
        binding.layoutIpLoading.visibility = View.VISIBLE
        binding.tvIpResult.visibility = View.GONE
        binding.btnUseDetectedTz.visibility = View.GONE
        binding.btnTestIp.isEnabled = false

        viewLifecycleOwner.lifecycleScope.launch {
            val result = ProxyTester.testProxy(config)
            if (_binding == null) return@launch

            binding.layoutIpLoading.visibility = View.GONE
            binding.tvIpResult.visibility = View.VISIBLE
            binding.btnTestIp.isEnabled = true

            result.onSuccess { info ->
                detectedTimezoneId = info.timezoneId
                val mode = if (config == null) "Direct (No Proxy)" else "Proxy (${config.scheme.name})"
                val text = buildString {
                    appendLine("Mode: $mode")
                    appendLine("Public IP: ${info.ip}")
                    appendLine("Country: ${info.country} (${info.countryCode})")
                    appendLine("City: ${info.city}")
                    appendLine("ISP: ${info.isp}")
                    append("Timezone: ${info.timezoneId}")
                    if (info.timezoneUtc.isNotBlank()) {
                        append(" (UTC ${info.timezoneUtc})")
                    }
                }
                binding.tvIpResult.text = text
                binding.btnUseDetectedTz.visibility =
                    if (info.timezoneId.isNotBlank()) View.VISIBLE else View.GONE
            }.onFailure { err ->
                detectedTimezoneId = null
                binding.tvIpResult.text = "Check failed: ${err.message ?: "Connection error"}"
                binding.btnUseDetectedTz.visibility = View.GONE
            }
        }
    }

    private fun selectMatchingChip(tz: String) {
        val matchId = presetMap.entries.firstOrNull { it.value.equals(tz, ignoreCase = true) }?.key
        if (matchId != null) {
            binding.chipGroupTimezones.check(matchId)
        } else {
            binding.chipGroupTimezones.clearCheck()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_PROXY_URL = "arg_proxy_url"
        private const val ARG_PROXY_ACTIVE = "arg_proxy_active"
        private const val ARG_TIMEZONE = "arg_timezone"

        fun newInstance(
            proxyUrl: String,
            isProxyActive: Boolean,
            timezoneId: String?
        ): ProxyTimezoneBottomSheet {
            return ProxyTimezoneBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_PROXY_URL, proxyUrl)
                    putBoolean(ARG_PROXY_ACTIVE, isProxyActive)
                    putString(ARG_TIMEZONE, timezoneId.orEmpty())
                }
            }
        }
    }
}
