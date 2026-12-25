package fansirsqi.xposed.sesame.task.otherTask2.eleme

import fansirsqi.xposed.sesame.util.Files
import fansirsqi.xposed.sesame.util.Log
import org.json.JSONObject

/**
 * 饿了么设置页弹窗 UI（账号状态、设备机型、兑换商城列表与详情）
 * 从 ElemeMtopUtil 拆分出来，保持网络协议层与 UI 层职责分离
 */
object ElemeDialogs {
    /** 复制文本到剪贴板，Android 13+ 由系统弹出隐私提示 */
    private fun copyTextToClipboard(context: android.content.Context, text: String) {
        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("ElemeCK", text))
    }

    fun isDarkThemeMode(context: android.content.Context?): Boolean {
        if (context == null) return false
        return runCatching {
            fansirsqi.xposed.sesame.ui.theme.app.HolidayTheme.shouldUseDarkTheme()
        }.getOrElse {
            (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
    }

    /**
     * 原生机型查看弹窗（精简版）：仅显示当前生效机型，UA 的编辑与按机型生成统一在 Web 设置页完成
     */
    @JvmStatic
    @JvmOverloads
    fun showActiveProfileDialog(context: android.content.Context? = null) {
        if (context == null) return
        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return

        val profile = ElemeMtopUtil.getActiveProfile()
        val displayName = ElemeMtopUtil.formatBrandModelDisplay(profile.brand, profile.marketingName, profile.model)
        val source = if (ElemeTask.getElemeCustomUa().value.orEmpty().trim().isEmpty()) "内置模板（按当前机型生成）" else "自定义 UA"
        val detailMsg = "当前机型：$displayName\nUA 来源：$source"

        val isNight = isDarkThemeMode(context)
        val primaryTextColor = if (isNight) android.graphics.Color.parseColor("#E0E0E0") else android.graphics.Color.parseColor("#212121")
        val positiveButtonColor = if (isNight) android.graphics.Color.parseColor("#81C784") else android.graphics.Color.parseColor("#2E7D32")

        val dialog = androidx.appcompat.app.AlertDialog.Builder(context)
            .setTitle("设备机型")
            .setMessage(detailMsg)
            .setPositiveButton("确定", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setTextColor(positiveButtonColor)
        }
        dialog.findViewById<android.widget.TextView>(android.R.id.message)?.setTextColor(primaryTextColor)

        dialog.show()
    }

    /**
     * 从磁盘直读当前账号 status.json 的 flagList（设置进程与钩子进程内存隔离，
     * 直接读文件才能拿到钩子进程写入的当日任务完成标记）
     */
    private fun readTodayFlags(): Set<String> {
        return runCatching {
            val f = Files.getStatusFile(fansirsqi.xposed.sesame.util.maps.UserMap.currentUid) ?: return emptySet()
            val json = Files.readFromFile(f)
            if (json.isBlank()) return emptySet()
            val arr = JSONObject(json).optJSONArray("flagList") ?: return emptySet()
            val set = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val v = arr.optString(i)
                if (v.isNotEmpty()) set.add(v)
            }
            set
        }.getOrDefault(emptySet())
    }

    /**
     * 原生账号状态弹窗：展示支付宝/饿了么账号信息、CK 凭据有效期与来源、当前设备指纹、
     * 风控名单数量与今日任务完成状态；底部提供「校验并刷新CK」手动触发会话校验与 72h 换票自愈
     */
    @JvmStatic
    @JvmOverloads
    fun showAccountStatusDialog(context: android.content.Context? = null) {
        if (context == null) return
        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return

        val isNight = isDarkThemeMode(context)
        val primaryTextColor = if (isNight) android.graphics.Color.parseColor("#E0E0E0") else android.graphics.Color.parseColor("#212121")
        val positiveButtonColor = if (isNight) android.graphics.Color.parseColor("#81C784") else android.graphics.Color.parseColor("#2E7D32")
        val neutralButtonColor = if (isNight) android.graphics.Color.parseColor("#64B5F6") else android.graphics.Color.parseColor("#1976D2")

        // CK 凭据状态描述
        val cookieStatus = ElemeAuth.getCookieStatus()
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
        val ckText = when {
            !cookieStatus.exists -> "不存在（尚未绑定或从未刷新过）"
            cookieStatus.valid -> {
                val remainHours = Math.max(1L, (cookieStatus.expiresAt - System.currentTimeMillis()) / 3600000L)
                "有效（至 ${fmt.format(java.util.Date(cookieStatus.expiresAt))}，剩余约 ${remainHours} 小时）"
            }
            else -> "已过期或临期（将在下次任务执行时自动刷新）"
        }

        // 当前设备指纹（品牌 + 营销名 + 型号代码 格式）
        val profile = ElemeMtopUtil.getActiveProfile()
        val displayName = ElemeMtopUtil.formatBrandModelDisplay(profile.brand, profile.marketingName, profile.model)
        val uaSource = if (ElemeTask.getElemeCustomUa().value.orEmpty().trim().isEmpty()) "内置模板（按当前机型生成）" else "自定义 UA"
        // 自定义 UA 可能是历史遗留的 UC/浏览器结构（UCBrowser+GCanvas），与小程序 WebView 指纹不一致，需明确提示
        val activeUa = profile.httpUa()
        val uaIssues = profile.consistencyIssues()
        val uaStructLine = (if (ElemeMtopUtil.isMiniProgramUa(activeUa)) {
            "• UA 结构: 与支付宝小程序 WebView 一致"
        } else {
            "• UA 结构: ⚠ 非小程序 WebView 结构（建议点「恢复默认」重生成）"
        }) + if (uaIssues.isEmpty()) "" else "\n• 指纹一致性: ⚠ " + uaIssues.joinToString("；")

        // 风控名单数量
        val riskCount = ElemeTask.getElemeRiskTasks().value.size

        // 今日状态：任务未完成环节每次触发都会重新拉取并处理；签到/夺宝/下单抽奖为每日单次，
        // 完成后置位标记当日不再请求
        val flags = readTodayFlags()
        val todayText = "• 幸运星签到: ${if (flags.contains(FreeOrderTask.FLAG_SIGNIN)) "已完成" else "未完成"}\n" +
                "• 免单打卡: ${if (flags.contains(FreeOrderTask.FLAG_ETMD_SIGNIN)) "已完成" else "未完成"}\n" +
                "• 免单抽奖: ${if (flags.contains(FreeOrderTask.FLAG_ETMD_WON)) "🎉 今日已抽中免单" else "未中免单"}\n" +
                "• 扭蛋券活动: ${if (flags.contains(ElemeGashaponTask.FLAG_GASHAPON_DONE)) "已完成" else "待执行/有余券"}\n" +
                "• 夺宝抽奖: ${if (flags.contains(FreeOrderTask.FLAG_LOTTERY_DONE)) "次数已用完" else "未完成"}\n" +
                "• 下单免单抽奖: ${if (flags.contains(FreeOrderTask.FLAG_ORDER_FREE)) "已抽" else "未抽"}"

        // 支付宝账号仅显示脱敏 UID，不展示昵称/姓名
        val alipayUidRaw = fansirsqi.xposed.sesame.util.maps.UserMap.currentUid.orEmpty()
        val alipayUid = if (alipayUidRaw.length > 8) alipayUidRaw.take(4) + "***" + alipayUidRaw.takeLast(4) else alipayUidRaw.ifEmpty { "未知" }
        val elemeInfoLine = ElemeAuth.getElemeAccountLine()
        val detailMsg = "【账号信息】\n" +
                "• $elemeInfoLine\n" +
                "• 支付宝: $alipayUid\n\n" +
                "【CK 凭据状态】\n" +
                "• 状态: $ckText\n" +
                "• 来源: ${cookieStatus.source}\n\n" +
                "【设备指纹】\n" +
                "• 当前机型: $displayName\n" +
                "• UA 来源: $uaSource\n" +
                "$uaStructLine\n\n" +
                "【风控与今日状态】\n" +
                "• 风控名单: $riskCount 个任务\n" +
                todayText

        val dialog = androidx.appcompat.app.AlertDialog.Builder(context)
            .setTitle("账号状态")
            .setMessage(detailMsg)
            .setPositiveButton("关闭", null)
            .setNegativeButton("复制CK") { _, _ ->
                val ck = ElemeAuth.peekCookie()
                if (ck.isEmpty()) {
                    fansirsqi.xposed.sesame.hook.Toast.show("当前没有可用 CK，请先执行任务或手动授权")
                } else {
                    copyTextToClipboard(context, ck)
                    fansirsqi.xposed.sesame.hook.Toast.show("CK 已复制到剪贴板（${ck.length} 字符）")
                }
            }
            .setNeutralButton("校验CK") { _, _ ->
                val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
                val loading = runCatching {
                    @Suppress("DEPRECATION")
                    android.app.ProgressDialog(context).apply {
                        setMessage("正在校验饿了么 CK...")
                        setCancelable(false)
                        show()
                    }
                }.getOrNull()
                Thread {
                    val outcome = runCatching {
                        val ck = ElemeAuth.peekCookie()
                        if (ck.isEmpty()) {
                            false to "当前没有可用 CK。\n请等待支付宝内自动执行任务时获取，或在支付宝打开一次饿了么小程序完成授权。"
                        } else {
                            val res = LuckyStarRpcCall.checkLoginResult(ck)
                            if (res.isSuccess && !res.isNotLogin) {
                                true to "CK 校验通过（有效，共 ${ck.length} 字符）"
                            } else if (!res.isNotLogin) {
                                true to "CK 登录态有效（业务接口返回: ${res.errorCode} ${res.errorMsg}）"
                            } else {
                                false to "CK 已失效，设置页不支持跨进程换票。\n请等待支付宝内自动执行任务时刷新，或在支付宝打开一次饿了么小程序重新授权。"
                            }
                        }
                    }.getOrElse { e ->
                        false to "校验异常: ${e.message ?: e.javaClass.simpleName}"
                    }
                    mainHandler.post {
                        runCatching { loading?.dismiss() }
                        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return@post
                        runCatching {
                            android.widget.Toast.makeText(
                                context.applicationContext,
                                if (outcome.first) "CK 校验通过" else "CK 无效或已失效",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                        runCatching {
                            androidx.appcompat.app.AlertDialog.Builder(context)
                                .setTitle(if (outcome.first) "校验成功" else "校验失败")
                                .setMessage(outcome.second)
                                .setPositiveButton("确定") { _, _ ->
                                    showAccountStatusDialog(context)
                                }
                                .show()
                        }
                    }
                }.start()
            }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setTextColor(positiveButtonColor)
            dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)?.setTextColor(neutralButtonColor)
            dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE)?.setTextColor(neutralButtonColor)
            // 长按仍可选中任意片段；整条 CK 走「复制CK」按钮，避免长选择手柄在长文本里难以操作
            // 不额外设置 movementMethod：setTextIsSelectable(true) 已自带 ArrowKeyMovementMethod，
            // 换成 LinkMovementMethod 反而会让长按选择失效
            dialog.findViewById<android.widget.TextView>(android.R.id.message)?.setTextIsSelectable(true)
        }
        dialog.findViewById<android.widget.TextView>(android.R.id.message)?.setTextColor(primaryTextColor)

        dialog.show()
    }

    /**
     * 弹窗展示饿了么幸运星兑换商城商品列表、所需星数与补货状态
     * 打开弹窗仅渲染本地缓存数据，绝不主动发起网络请求；仅当用户点击「拉取最新」按钮时才请求网络
     * 全面防御 Activity 生命周期销毁、BadTokenException、窗口泄露与跨线程闪退
     * @param fetchFirst true 表示由用户手动触发网络拉取（展示加载框并在成功后刷新弹窗）
     */
    fun showMallListDialog(context: android.content.Context? = null, fetchFirst: Boolean = false) {
        if (context == null) return
        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) {
            return
        }

        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

        // 安全展示现代化加载对话框（增加 try-catch 容灾，支持用户返回取消，避免死锁）
        val isNight = isDarkThemeMode(context)
        val primaryTextColor = if (isNight) android.graphics.Color.parseColor("#E0E0E0") else android.graphics.Color.parseColor("#212121")
        val positiveButtonColor = if (isNight) android.graphics.Color.parseColor("#81C784") else android.graphics.Color.parseColor("#2E7D32")
        val neutralButtonColor = if (isNight) android.graphics.Color.parseColor("#64B5F6") else android.graphics.Color.parseColor("#1976D2")

        // 本地缓存优先：直接渲染本地缓存商品列表，绝不主动请求网络。
        // 星数取最近一次拉取的持久化快照（每日任务/手动刷新写入），刷新时间一并展示。
        if (!fetchFirst) {
            val cachedItems = fansirsqi.xposed.sesame.entity.ElemeMallEntity.getList().filter { it.id != "0" }
            val cachedStars = fansirsqi.xposed.sesame.entity.ElemeMallEntity.getLastStarAmount()
            val starDisplay = if (cachedStars >= 0) "$cachedStars" else "未获取（点「拉取最新」获取）"
            val refreshMs = fansirsqi.xposed.sesame.entity.ElemeMallEntity.getLastRefreshTime()
            val refreshDisplay = if (refreshMs > 0) {
                java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(refreshMs))
            } else {
                "从未刷新"
            }
            showMallContentDialog(context, isNight, starDisplay, cachedItems, refreshDisplay)
            return
        }

        var progressDialog: android.app.Dialog? = null
        runCatching {
            val loadingView = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                setPadding(60, 50, 60, 50)
                gravity = android.view.Gravity.CENTER_VERTICAL
                val progressBar = android.widget.ProgressBar(context).apply {
                    val pLp = android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = 40 }
                    layoutParams = pLp
                }
                val textView = android.widget.TextView(context).apply {
                    text = "正在拉取饿了么兑换商城数据..."
                    textSize = 15f
                    setTextColor(primaryTextColor)
                }
                addView(progressBar)
                addView(textView)
            }
            progressDialog = androidx.appcompat.app.AlertDialog.Builder(context)
                .setView(loadingView)
                .setCancelable(true)
                .create().apply {
                    setCanceledOnTouchOutside(false)
                    show()
                }
        }.onFailure {
            fansirsqi.xposed.sesame.hook.Toast.show("正在拉取商城数据，请稍候...")
        }

        Thread {
            try {
                val initCookie = ElemeAuth.ensureCookie()
                if (initCookie.isEmpty()) {
                    mainHandler.post {
                        runCatching { progressDialog?.dismiss() }
                        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return@post
                        runCatching {
                            androidx.appcompat.app.AlertDialog.Builder(context)
                                .setTitle("兑换商城")
                                .setMessage("未获取到饿了么有效登录凭据，请确保已绑定账号或在支付宝打开饿了么完成授权。")
                                .setPositiveButton("确定", null)
                                .show()
                        }
                    }
                    return@Thread
                }
                val cookie = ElemeAuth.validateOrRefreshCookie(initCookie) ?: initCookie
                val mallResp = LuckyStarRpcCall.queryMallList(cookie)
                val propResp = LuckyStarRpcCall.queryProperty(cookie)

                // 提取星星数（持久化由 ElemeMallEntity.recordFetchSnapshot 统一负责）
                val data = propResp?.optJSONObject("data") ?: propResp
                val prop = data?.optJSONObject("property") ?: data?.optJSONObject("data")?.optJSONObject("property")
                val starAmount = prop?.optJSONObject("data")?.optJSONObject("STAR")?.optInt("amount", 0)
                    ?: prop?.optInt("amount", 0) ?: 0

                // 提取商城商品并更新本地持久化缓存
                if (mallResp != null) {
                    fansirsqi.xposed.sesame.entity.ElemeMallEntity.updateFromMallResponse(mallResp)
                    // 手动刷新也记录快照，刷新时间与星数同步落盘
                    fansirsqi.xposed.sesame.entity.ElemeMallEntity.recordFetchSnapshot(
                        System.currentTimeMillis(), starAmount
                    )
                } else {
                    // 手动刷新失败必须留痕：否则弹窗仍显示旧缓存，用户会误以为拉取成功
                    val err = ElemeMtopUtil.lastError ?: "接口未返回有效数据"
                    val raw = ElemeMtopUtil.lastResponse ?: "无原始响应"
                    Log.error("ElemeMtopUtil", "[兑换商城] ❌ 拉取商品失败: $err\n完整响应:\n$raw")
                    Log.other("饿了么", "[兑换商城] ❌ 拉取商品失败: ${err.lineSequence().firstOrNull().orEmpty()}")
                }
                val mallItems = fansirsqi.xposed.sesame.entity.ElemeMallEntity.getList().filter { it.id != "0" }

                mainHandler.post {
                    runCatching { progressDialog?.dismiss() }
                    if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return@post
                    runCatching {
                        val nowDisplay = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
                        showMallContentDialog(context, isNight, "$starAmount", mallItems, nowDisplay)
                    }
                }
            } catch (e: Throwable) {
                mainHandler.post {
                    runCatching { progressDialog?.dismiss() }
                    if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return@post
                    runCatching {
                        androidx.appcompat.app.AlertDialog.Builder(context)
                            .setTitle("兑换商城")
                            .setMessage("查询失败: ${e.message}")
                            .setPositiveButton("确定", null)
                            .show()
                    }
                }
            }
        }.start()
    }

    /**
     * 构建商城商品列表滚动视图（顶部资产汇总条 + 商品卡片 + 底部提示）
     * @param starDisplay 顶部汇总条展示的幸运星文本（缓存模式下可能为「未获取」占位提示）
     */
    private fun buildMallScrollView(
        context: android.content.Context,
        isNight: Boolean,
        starDisplay: String,
        mallItems: List<fansirsqi.xposed.sesame.entity.ElemeMallEntity>,
        refreshDisplay: String = ""
    ): android.widget.ScrollView {
        val primaryTextColor = if (isNight) android.graphics.Color.parseColor("#E0E0E0") else android.graphics.Color.parseColor("#212121")
        val secondaryColor = if (isNight) android.graphics.Color.parseColor("#B0BEC5") else android.graphics.Color.parseColor("#666666")
        // 星数是否已知：差额「差 N 星」由服务端按当时星数算出，星数未获取时该差额已过期，不得展示以免自相矛盾
        val starKnown = starDisplay.toIntOrNull() != null
        val accentColor = if (isNight) android.graphics.Color.parseColor("#64B5F6") else android.graphics.Color.parseColor("#1976D2")
        val okColor = if (isNight) android.graphics.Color.parseColor("#81C784") else android.graphics.Color.parseColor("#34A853")
        val lackColor = if (isNight) android.graphics.Color.parseColor("#FFB74D") else android.graphics.Color.parseColor("#FF976A")
        val barBgColor = if (isNight) android.graphics.Color.parseColor("#232427") else android.graphics.Color.parseColor("#F4F6F8")
        val cardBorderColor = if (isNight) android.graphics.Color.parseColor("#383A3E") else android.graphics.Color.parseColor("#EBEDF0")

        val scrollView = android.widget.ScrollView(context).apply {
            isFillViewport = true
        }
        val container = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(40, 20, 40, 20)
        }
        scrollView.addView(container)

        // 顶部资产汇总条（圆角底色：当前幸运星 + 商品数 + 已选自动兑换数）
        val summaryBar = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            setPadding(28, 18, 28, 18)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(barBgColor)
                cornerRadius = 16f
            }
        }
        // 汇总条用单个 TextView + Spannable 一行显示，避免多个子 View 在窄屏被挤成竖排（与秒杀列表并集计算已选数）
        val selectedCount = mallItems.count { item ->
            val s1 = runCatching { ElemeTask.getElemeExchangeItems().value }.getOrNull() ?: emptySet<String>()
            val s2 = runCatching { fansirsqi.xposed.sesame.task.exchange.FlashSaleModule.elemeMallList.value }.getOrNull() ?: emptySet<String>()
            s1.contains(item.id) || s2.contains(item.id)
        }
        val summaryText = android.text.SpannableStringBuilder().apply {
            fun appendSeg(label: String, value: String, valueColor: Int) {
                append(label)
                val s = length
                append(value)
                setSpan(android.text.style.ForegroundColorSpan(valueColor), s, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            appendSeg("幸运星 ", starDisplay, accentColor)
            appendSeg("  ·  商品 ", "${mallItems.size}", accentColor)
            appendSeg("  ·  已选 ", "$selectedCount", okColor)
            if (refreshDisplay.isNotEmpty()) {
                appendSeg("  ·  刷新 ", refreshDisplay, secondaryColor)
            }
        }
        summaryBar.addView(android.widget.TextView(context).apply {
            text = summaryText
            textSize = 13f
            setTextColor(secondaryColor)
            setSingleLine(true)
        })
        container.addView(summaryBar)

        if (mallItems.isEmpty()) {
            val emptyTv = android.widget.TextView(context).apply {
                text = "\n本地暂无商城商品缓存，请点击下方「拉取最新」手动获取实时数据（弹窗打开绝不自动请求网络）。"
                textSize = 13.5f
                setTextColor(secondaryColor)
                setPadding(0, 24, 0, 24)
            }
            container.addView(emptyTv)
        } else {
            for (item in mallItems) {
                val title = if (item.pureTitle.isNotEmpty()) item.pureTitle else item.name
                val statusPair = when {
                    // 仅当星数已知时才展示差额，否则该差额是上次拉取的过期快照，与顶部「未获取」矛盾
                    starKnown && item.gapAmount > 0 -> "差 ${item.gapAmount} 星" to lackColor
                    starKnown && item.exchangeStatus == "PROPERTY_NOT_ENOUGH" -> "星数不足" to lackColor
                    item.exchangeStatus == "SOLD_OUT" -> "已抢光" to secondaryColor
                    item.exchangeStatus in listOf("", "INIT", "EXCHANGE_ABLE", "CAN_EXCHANGE", "ONLINE") -> "可兑换" to okColor
                    else -> item.exchangeStatus to secondaryColor
                }

                // 商品卡片：圆角边框容器 + 三段着色富文本标题（名称/星数/状态）
                val card = android.widget.LinearLayout(context).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    setPadding(24, 20, 24, 20)
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(android.graphics.Color.TRANSPARENT)
                        setStroke(2, cardBorderColor)
                        cornerRadius = 18f
                    }
                    isClickable = true
                    isFocusable = true
                }

                val tvTitle = android.widget.TextView(context).apply {
                    val span = android.text.SpannableStringBuilder()
                    var s0 = span.length; span.append(title)
                    span.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), s0, span.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    s0 = span.length; span.append("  [${item.consumeAmount}星]")
                    span.setSpan(android.text.style.ForegroundColorSpan(accentColor), s0, span.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    s0 = span.length; span.append("  (${statusPair.first})")
                    span.setSpan(android.text.style.ForegroundColorSpan(statusPair.second), s0, span.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    text = span
                    textSize = 14f
                    setTextColor(primaryTextColor)
                    setLineSpacing(2f, 1f)
                }

                // 仅当服务端返回真实补货/秒杀时间才显示「补货: 时间」；无数据时不显示该行，避免无意义兜底文案
                card.addView(tvTitle)
                if (item.timeDesc.isNotEmpty()) {
                    val tvTime = android.widget.TextView(context).apply {
                        text = "补货: ${item.timeDesc}"
                        textSize = 12f
                        setTextColor(secondaryColor)
                        setPadding(0, 6, 0, 0)
                    }
                    card.addView(tvTime)
                }
                if (item.stockDesc.isNotEmpty()) {
                    val tvStock = android.widget.TextView(context).apply {
                        text = "库存: ${item.stockDesc}"
                        textSize = 11.5f
                        setTextColor(secondaryColor)
                        setPadding(0, 3, 0, 0)
                    }
                    card.addView(tvStock)
                }

                // 自动兑换勾选框：直接读写【目标兑换商品】与【秒杀任务】勾选集合，双向联调并实时落盘
                val cbExchange = android.widget.CheckBox(context).apply {
                    text = "自动兑换"
                    textSize = 12.5f
                    val isInitiallySelected = runCatching {
                        val s1 = ElemeTask.getElemeExchangeItems().value ?: emptySet<String>()
                        val s2 = fansirsqi.xposed.sesame.task.exchange.FlashSaleModule.elemeMallList.value ?: emptySet<String>()
                        s1.contains(item.id) || s2.contains(item.id)
                    }.getOrDefault(false)
                    isChecked = isInitiallySelected
                    setTextColor(if (isChecked) okColor else secondaryColor)
                    setPadding(0, 6, 0, 0)
                    setOnCheckedChangeListener { _, checked ->
                        // 全链路容灾：任何异常（配置未加载、UID 为空、磁盘写入失败）都不得冒泡导致设置页闪退
                        runCatching {
                            val set1 = LinkedHashSet(
                                runCatching { ElemeTask.getElemeExchangeItems().value }.getOrNull() ?: emptySet<String>()
                            )
                            val set2 = LinkedHashSet(
                                runCatching { fansirsqi.xposed.sesame.task.exchange.FlashSaleModule.elemeMallList.value }.getOrNull() ?: emptySet<String>()
                            )
                            if (checked) {
                                set1.add(item.id)
                                set2.add(item.id)
                                // 自动开启秒杀任务开关
                                fansirsqi.xposed.sesame.task.exchange.FlashSaleModule.enableElemeMall.value = true
                                // 若商品有明确补货整点，自动同步设置秒杀开抢时间
                                if (item.restockHour in 0..23) {
                                    fansirsqi.xposed.sesame.task.exchange.FlashSaleModule.elemeMallTargetHour.value = item.restockHour
                                }
                            } else {
                                set1.remove(item.id)
                                set2.remove(item.id)
                                if (set1.isEmpty() && set2.isEmpty()) {
                                    fansirsqi.xposed.sesame.task.exchange.FlashSaleModule.enableElemeMall.value = false
                                }
                            }
                            ElemeTask.getElemeExchangeItems().value = set1
                            fansirsqi.xposed.sesame.task.exchange.FlashSaleModule.elemeMallList.value = set2
                            setTextColor(if (checked) okColor else secondaryColor)
                            // 配置落盘放在后台线程，避免在主线程做磁盘 IO 卡顿/ANR
                            Thread {
                                runCatching {
                                    fansirsqi.xposed.sesame.data.Config.save(
                                        fansirsqi.xposed.sesame.util.maps.UserMap.currentUid, true
                                    )
                                }.onFailure { t ->
                                    fansirsqi.xposed.sesame.util.Log.error("ElemeMall", "勾选兑换商品保存失败: ${t.message}")
                                }
                            }.start()
                            val extraTip = if (checked && item.restockHour in 0..23) "（已联动秒杀任务，开抢时间: ${item.restockHour}点）" else if (checked) "（已联动开启秒杀任务）" else ""
                            fansirsqi.xposed.sesame.hook.Toast.show(if (checked) "已勾选自动兑换: $title$extraTip" else "已取消自动兑换: $title")
                        }.onFailure { t ->
                            fansirsqi.xposed.sesame.util.Log.error("ElemeMall", "勾选兑换商品异常: ${t.message}")
                        }
                    }
                }
                card.addView(cbExchange)

                val tvHint = android.widget.TextView(context).apply {
                    text = "点击卡片查看完整详情与门槛规则"
                    textSize = 11.5f
                    setTextColor(accentColor)
                    setPadding(0, 5, 0, 0)
                }
                card.addView(tvHint)

                card.setOnClickListener {
                    showMallItemDetailDialog(context, item, isNight)
                }

                container.addView(
                    card,
                    android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { setMargins(0, 12, 0, 0) }
                )
            }

            val tipTv = android.widget.TextView(context).apply {
                text = "\n提示: 在商品卡片内勾选「自动兑换」（已与【秒杀任务】完全联调打通，勾选即自动开启秒杀任务并同步补货整点！）。"
                textSize = 12f
                setTextColor(secondaryColor)
                setPadding(0, 10, 0, 10)
            }
            container.addView(tipTv)
        }
        return scrollView
    }

    /**
     * 展示商城列表弹窗（底部按钮：关闭 / 拉取最新；「拉取最新」才发起网络请求）
     */
    private fun showMallContentDialog(
        context: android.content.Context,
        isNight: Boolean,
        starDisplay: String,
        mallItems: List<fansirsqi.xposed.sesame.entity.ElemeMallEntity>,
        refreshDisplay: String = ""
    ) {
        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return
        val positiveButtonColor = if (isNight) android.graphics.Color.parseColor("#81C784") else android.graphics.Color.parseColor("#2E7D32")
        val neutralButtonColor = if (isNight) android.graphics.Color.parseColor("#64B5F6") else android.graphics.Color.parseColor("#1976D2")

        runCatching {
            val scrollView = buildMallScrollView(context, isNight, starDisplay, mallItems, refreshDisplay)
            val d = androidx.appcompat.app.AlertDialog.Builder(context)
                .setTitle("幸运星兑换商城")
                .setView(scrollView)
                .setPositiveButton("关闭", null)
                // 必须声明 Neutral 按钮，否则 Dialog 不会创建它，OnShowListener 里取到的为 null，刷新入口消失
                .setNeutralButton("拉取最新") { _, _ ->
                    runCatching { showMallListDialog(context, true) }
                }
                .create()
            d.setOnShowListener {
                d.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setTextColor(positiveButtonColor)
                d.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)?.setTextColor(neutralButtonColor)
            }
            d.show()
        }
    }

    /**
     * 单个商品的完整详情弹窗（展示秒杀兑换时间表、使用规则、门槛与库存）
     */
    private fun showMallItemDetailDialog(
        context: android.content.Context,
        item: fansirsqi.xposed.sesame.entity.ElemeMallEntity,
        isNight: Boolean
    ) {
        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return

        val primaryTextColor = if (isNight) android.graphics.Color.parseColor("#E0E0E0") else android.graphics.Color.parseColor("#212121")
        val positiveButtonColor = if (isNight) android.graphics.Color.parseColor("#81C784") else android.graphics.Color.parseColor("#2E7D32")
        val neutralButtonColor = if (isNight) android.graphics.Color.parseColor("#64B5F6") else android.graphics.Color.parseColor("#1976D2")

        val detailText = item.fullDetailText
        val scrollView = android.widget.ScrollView(context)
        val tv = android.widget.TextView(context).apply {
            text = detailText
            textSize = 13.5f
            setTextColor(primaryTextColor)
            setPadding(50, 30, 50, 20)
            setLineSpacing(6f, 1f)
            setTextIsSelectable(true)
        }
        scrollView.addView(tv)

        val displayTitle = if (item.pureTitle.isNotEmpty()) item.pureTitle else item.name
        val detailDialog = androidx.appcompat.app.AlertDialog.Builder(context)
            .setTitle(displayTitle)
            .setView(scrollView)
            .setPositiveButton("关闭", null)
            .setNeutralButton("复制详情") { _, _ ->
                runCatching {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    if (cm != null) {
                        val clipData = android.content.ClipData.newPlainText("ElemeItemDetail", detailText)
                        cm.setPrimaryClip(clipData)
                        fansirsqi.xposed.sesame.hook.Toast.show("商品详情已复制到剪贴板！")
                    }
                }
            }
            .create()

        detailDialog.setOnShowListener {
            detailDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setTextColor(positiveButtonColor)
            detailDialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)?.setTextColor(neutralButtonColor)
        }

        runCatching { detailDialog.show() }
    }
}
