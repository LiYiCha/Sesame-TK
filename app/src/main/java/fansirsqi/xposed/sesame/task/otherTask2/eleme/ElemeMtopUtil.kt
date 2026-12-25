package fansirsqi.xposed.sesame.task.otherTask2.eleme

import fansirsqi.xposed.sesame.hook.ApplicationHook
import fansirsqi.xposed.sesame.util.DataStore
import fansirsqi.xposed.sesame.util.Files
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.RandomUtil
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

/**
 * 饿了么 H5 MTOP 签名与请求协议工具
 * 基于真实抓包逆向算法：sign = md5("&" + t + "&12574478&" + data)
 * 支持多主流机型设备指纹库（vivo、Xiaomi、OPPO、HONOR、HUAWEI、Samsung）真实动态随机生成与轮换
 */
object ElemeMtopUtil {
    private const val TAG = "ElemeMtopUtil"
    const val APP_KEY = "12574478"
    const val JSV = "2.4.12"

    /** tb.log 抓包实测：支付宝小程序 WebView 内核版本 */
    private const val CAPTURED_CHROME_VERSION = "126.0.6478.122"
    /** tb.log 抓包实测：支付宝小程序 MYWeb 容器版本 */
    private const val CAPTURED_MYWEB_VERSION = "1.11.126.260911211123"

    /**
     * 账号级风控标记（对齐 幸运星.py 的 risk_flagged）：
     * 服务端返回 FAIL_BIZ_USER_RISK / 用户存在风险 / USER_RISK 说明账号已被平台标记，
     * 此时继续发任何请求只会加重标记，因此本轮立即停止一切请求。
     */
    @Volatile
    var accountRiskFlagged: Boolean = false
        private set

    /** 每轮任务开始时复位账号级风控标记 */
    @JvmStatic
    fun resetAccountRiskFlag() {
        accountRiskFlagged = false
    }

    @Volatile
    var lastError: String? = null
    @Volatile
    var lastResponse: String? = null

    // 单次会话级指纹缓存：确保单次任务执行生命周期内所有接口使用完全相同的真实设备指纹
    @Volatile
    private var sessionProfile: DeviceProfile? = null
    private var sessionProfileUa: String? = null

    data class DeviceProfile(
        val brand: String,
        val model: String,
        val brandModel: String,
        val release: String,
        val buildId: String,
        val alipayVer: String,
        val chromeVer: String,
        val ucVer: String,
        val screenWs: String,
        val deviceId: String,
        val customHttpUa: String? = null,
        val marketingName: String? = null
    ) {
        fun eleUa(appId: String = ElemeAuth.APP_ID): String =
            "RenderWay/miniProgram MiniAppId/$appId MiniAppVersion/12.1.53 DeviceId/$deviceId AppName/ap $brandModel Android/$release AlipayClient/$alipayVer AliApp(AP/$alipayVer) userMode/student channel/mini_app subChannel/miniapp.alipay subSubChannel/miniapp.alipay.et"

        /**
         * 指纹一致性自检：UA 必须与当前 DeviceProfile 自洽。
         *
         * 只检查「模板里由 profile 填进去的字段」，不判断外部服务是否认可这组指纹；
         * 返回空列表表示 UA 与指纹一致。
         */
        fun consistencyIssues(): List<String> {
            val ua = httpUa()
            val issues = ArrayList<String>(4)
            if (!ua.contains("Android $release")) issues.add("Android 版本应为 $release")
            if (!ua.contains(model)) issues.add("机型应为 $model")
            if (!ua.contains("Build/$buildId")) issues.add("Build ID 应为 $buildId")
            if (!ua.contains("ws:$screenWs")) issues.add("分辨率段应为 ws:$screenWs")
            val aliApp = Regex("AliApp\\(AP/([^)]+)\\)").find(ua)?.groupValues?.get(1)
            val client = Regex("AlipayClient/([^\\s]+)").find(ua)?.groupValues?.get(1)
            if (aliApp != null && client != null && aliApp != client) {
                issues.add("AliApp($aliApp) 与 AlipayClient($client) 版本不一致")
            }
            return issues
        }

        fun httpUa(): String =
            if (!customHttpUa.isNullOrBlank()) {
                customHttpUa
            } else {
                // 设备段取型号代码本身：tb.log 实测形态为「V2238A」，
                // 旧实现对 vivo/iQOO 额外拼成「vivo V2238A」，与抓包不符，已移除
                val deviceToken = model
                // 严格对齐 tb.log 抓包中支付宝小程序 WebView 的真实 User-Agent 结构：
                // Chrome/<内核> MYWeb/<版本> UWS/<版本> UCBS/<版本> Mobile Safari/537.36
                // NebulaSDK/1.8.100112 Nebula AlipayDefined(...) AliApp(AP/...) AlipayClient/...
                // 注意 Region/CN 与 Ariver/<版本> 在抓包中是连写的，中间无空格
                "Mozilla/5.0 (Linux; Android $release; $deviceToken Build/$buildId; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/$chromeVer MYWeb/$ucVer UWS/3.22.2.9999 UCBS/3.22.2.9999_220000000000 Mobile Safari/537.36 NebulaSDK/1.8.100112 Nebula AlipayDefined(nt:WIFI,ws:$screenWs) AliApp(AP/$alipayVer) AlipayClient/$alipayVer Language/zh-Hans isConcaveScreen/false Region/CNAriver/$alipayVer"
            }

    }

    data class MtopResult(
        val isSuccess: Boolean,
        val isNotLogin: Boolean,
        val errorCode: String = "",
        val errorMsg: String = "",
        val data: JSONObject? = null,
        val rawJson: JSONObject? = null
    )

    private data class DeviceTemplate(
        val marketingName: String,
        val brand: String,
        val model: String,
        val brandModel: String,
        val defaultRelease: String,
        val buildId: String,
        val defaultScreen: String = "412|0|915"
    )

    // =========================================================================
    // 近几年真实热门市售手机机型库（涵盖 K70/K80 等热门类型及其各个细分实体机型）
    // =========================================================================

    // 1. Redmi K70 / K80 热门系列（即用户专门指定的“K70类型”及其具体真实机型）
    private val FAMILY_REDMI_K = listOf(
        DeviceTemplate("Redmi K70", "Redmi", "2311DRK48C", "Redmi/Xiaomi,2311DRK48C", "14", "UKQ1.230804.001", "412|0|915"),
        DeviceTemplate("Redmi K70 Pro", "Redmi", "23117RK66C", "Redmi/Xiaomi,23117RK66C", "14", "UKQ1.230804.001", "412|0|915"),
        DeviceTemplate("Redmi K70 至尊版", "Redmi", "2407FRK8EC", "Redmi/Xiaomi,2407FRK8EC", "14", "UKQ1.231003.002", "393|0|873"),
        DeviceTemplate("Redmi K70E", "Redmi", "2311FRAFDC", "Redmi/Xiaomi,2311FRAFDC", "14", "UKQ1.230804.001", "393|0|873"),
        DeviceTemplate("Redmi K80", "Redmi", "24117RK2CC", "Redmi/Xiaomi,24117RK2CC", "15", "VKQ1.240723.001", "412|0|915"),
        DeviceTemplate("Redmi K80 Pro", "Redmi", "24122RKC7C", "Redmi/Xiaomi,24122RKC7C", "15", "VKQ1.240723.001", "412|0|915")
    )

    // 2. 小米 14 / 15 旗舰系列
    private val FAMILY_XIAOMI_NUM = listOf(
        DeviceTemplate("Xiaomi 14", "Xiaomi", "23127PN0CC", "Xiaomi/Xiaomi,23127PN0CC", "14", "UKQ1.230804.001", "393|0|873"),
        DeviceTemplate("Xiaomi 14 Pro", "Xiaomi", "23116PN5BC", "Xiaomi/Xiaomi,23116PN5BC", "14", "UKQ1.230804.001", "412|0|915"),
        DeviceTemplate("Xiaomi 14 Ultra", "Xiaomi", "24031PN0DC", "Xiaomi/Xiaomi,24031PN0DC", "14", "AP3A.241005.015", "412|0|915"),
        DeviceTemplate("Xiaomi 15", "Xiaomi", "24129PN74C", "Xiaomi/Xiaomi,24129PN74C", "15", "VKQ1.240723.001", "393|0|873"),
        DeviceTemplate("Xiaomi 15 Pro", "Xiaomi", "24101PNB7C", "Xiaomi/Xiaomi,24101PNB7C", "15", "VKQ1.240723.001", "412|0|915")
    )

    // 3. vivo X100 / X200 / iQOO 系列
    private val FAMILY_VIVO_IQOO = listOf(
        DeviceTemplate("vivo Y70s SE", "vivo", "V2238A", "vivo/vivo,V2238A", "14", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("vivo X100", "vivo", "V2309A", "vivo/vivo,V2309A", "14", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("vivo X100 Pro", "vivo", "V2324A", "vivo/vivo,V2324A", "14", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("vivo X100 Ultra", "vivo", "V2366GA", "vivo/vivo,V2366GA", "14", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("vivo X100s", "vivo", "V2359A", "vivo/vivo,V2359A", "14", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("vivo X200", "vivo", "V2415A", "vivo/vivo,V2415A", "15", "AP3A.241005.015", "412|0|915"),
        DeviceTemplate("vivo X200 Pro", "vivo", "V2405A", "vivo/vivo,V2405A", "15", "AP3A.241005.015", "412|0|915"),
        DeviceTemplate("vivo X200 Pro mini", "vivo", "V2419A", "vivo/vivo,V2419A", "15", "AP3A.241005.015", "393|0|873"),
        DeviceTemplate("iQOO 12", "iQOO", "V2307A", "iQOO/vivo,V2307A", "14", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("iQOO 13", "iQOO", "V2408A", "iQOO/vivo,V2408A", "15", "AP3A.241005.015", "412|0|915"),
        DeviceTemplate("iQOO Neo9", "iQOO", "V2338A", "iQOO/vivo,V2338A", "14", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("iQOO Neo9S Pro+", "iQOO", "V2402A", "iQOO/vivo,V2402A", "14", "AP3A.240905.015", "412|0|915")
    )

    // 4. OPPO Find X7 / X8 / 一加 12 / 13 / Ace 系列
    private val FAMILY_OPPO_ONEPLUS = listOf(
        DeviceTemplate("OPPO Find X7", "OPPO", "PHZ110", "OPPO/OPPO,PHZ110", "14", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("OPPO Find X7 Ultra", "OPPO", "PHY110", "OPPO/OPPO,PHY110", "14", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("OPPO Find X8", "OPPO", "PKB110", "OPPO/OPPO,PKB110", "15", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("OPPO Find X8 Pro", "OPPO", "PKC110", "OPPO/OPPO,PKC110", "15", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("OnePlus 12", "OnePlus", "PJD110", "OnePlus/OnePlus,PJD110", "14", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("OnePlus 13", "OnePlus", "PJZ110", "OnePlus/OnePlus,PJZ110", "15", "AP3A.241005.015", "412|0|915"),
        DeviceTemplate("OnePlus Ace 3", "OnePlus", "PJE110", "OnePlus/OnePlus,PJE110", "14", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("OnePlus Ace 3 Pro", "OnePlus", "PJX110", "OnePlus/OnePlus,PJX110", "14", "AP3A.240905.015", "412|0|915"),
        DeviceTemplate("OnePlus Ace 5", "OnePlus", "PKG110", "OnePlus/OnePlus,PKG110", "15", "AP3A.241005.015", "412|0|915")
    )

    // 5. HONOR Magic 6 / 7 系列
    private val FAMILY_HONOR = listOf(
        DeviceTemplate("HONOR Magic6", "HONOR", "BVL-AN00", "HONOR/HONOR,BVL-AN00", "14", "HONORBVL-AN00", "412|0|915"),
        DeviceTemplate("HONOR Magic6 Pro", "HONOR", "BVL-AN10", "HONOR/HONOR,BVL-AN10", "14", "HONORBVL-AN10", "412|0|915"),
        DeviceTemplate("HONOR Magic7", "HONOR", "PTP-AN60", "HONOR/HONOR,PTP-AN60", "15", "HONORPTP-AN60", "412|0|915"),
        DeviceTemplate("HONOR Magic7 Pro", "HONOR", "PTP-AN10", "HONOR/HONOR,PTP-AN10", "15", "HONORPTP-AN10", "412|0|915"),
        DeviceTemplate("HONOR Magic V3", "HONOR", "FCP-AN10", "HONOR/HONOR,FCP-AN10", "14", "HONORFCP-AN10", "448|0|996"),
        DeviceTemplate("HONOR 200 Pro", "HONOR", "ELP-AN00", "HONOR/HONOR,ELP-AN00", "14", "HONORELP-AN00", "412|0|915")
    )

    // 6. HUAWEI Mate 60 / 70 / Pura 70 系列
    private val FAMILY_HUAWEI = listOf(
        DeviceTemplate("HUAWEI Mate 60 Pro", "HUAWEI", "ALN-AL00", "HUAWEI/HUAWEI,ALN-AL00", "14", "HUAWEIALN-AL00", "412|0|915"),
        DeviceTemplate("HUAWEI Mate 70 Pro", "HUAWEI", "HBN-AL00", "HUAWEI/HUAWEI,HBN-AL00", "15", "HUAWEIHBN-AL00", "412|0|915"),
        DeviceTemplate("HUAWEI Pura 70", "HUAWEI", "ADY-AL00", "HUAWEI/HUAWEI,ADY-AL00", "14", "HUAWEIADY-AL00", "412|0|915"),
        DeviceTemplate("HUAWEI Pura 70 Pro", "HUAWEI", "HBN-AL10", "HUAWEI/HUAWEI,HBN-AL10", "14", "HUAWEIHBN-AL10", "412|0|915"),
        DeviceTemplate("HUAWEI Pura 70 Ultra", "HUAWEI", "HBP-AL00", "HUAWEI/HUAWEI,HBP-AL00", "14", "HUAWEIHBP-AL00", "412|0|915")
    )

    // 7. Samsung Galaxy S24 / S25 系列
    private val FAMILY_SAMSUNG = listOf(
        DeviceTemplate("Galaxy S24", "samsung", "SM-S9210", "samsung/samsung,SM-S9210", "14", "UP1A.241005.007", "384|0|853"),
        DeviceTemplate("Galaxy S24 Ultra", "samsung", "SM-S9280", "samsung/samsung,SM-S9280", "14", "UP1A.241005.007", "412|0|915"),
        DeviceTemplate("Galaxy S25", "samsung", "SM-S9310", "samsung/samsung,SM-S9310", "15", "UP1A.241005.007", "384|0|853"),
        DeviceTemplate("Galaxy S25+", "samsung", "SM-S9360", "samsung/samsung,SM-S9360", "15", "UP1A.241005.007", "412|0|915"),
        DeviceTemplate("Galaxy S25 Ultra", "samsung", "SM-S9380", "samsung/samsung,SM-S9380", "15", "UP1A.241005.007", "412|0|915")
    )

    // 所有近几年真实热门机型汇总池
    private val ALL_REAL_MODELS: List<DeviceTemplate> =
        FAMILY_REDMI_K + FAMILY_XIAOMI_NUM + FAMILY_VIVO_IQOO + FAMILY_OPPO_ONEPLUS + FAMILY_HONOR + FAMILY_HUAWEI + FAMILY_SAMSUNG

    /**
     * WebView 内核版本：支付宝内置 UCCore 决定，同一支付宝版本下与设备无关，
     * 因此固定为 tb.log 抓包实测值 126.0.6478.122，而不是随机生成——
     * 随机版本号会随每次会话变化，本身就是明显的机器特征。
     */
    private fun generateDynamicChromeVer(): String = CAPTURED_CHROME_VERSION

    /**
     * MYWeb 容器版本：同样由支付宝小程序运行时决定，固定为 tb.log 实测值。
     * 注意这不是 UC 浏览器版本（旧实现误填 17.x），UA 中该段形态为 MYWeb/1.11.126.260911211123。
     */
    private fun generateDynamicUcVer(): String = CAPTURED_MYWEB_VERSION

    private fun generateRandomDeviceId(): String {
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789+/"
        return (1..24).map { chars[RandomUtil.nextInt(0, chars.length)] }.joinToString("")
    }

    private fun generateDynamicTemplate(mode: Int): DeviceTemplate {
        return when (mode) {
            3 -> FAMILY_REDMI_K[RandomUtil.nextInt(0, FAMILY_REDMI_K.size)]
            4 -> FAMILY_XIAOMI_NUM[RandomUtil.nextInt(0, FAMILY_XIAOMI_NUM.size)]
            5 -> FAMILY_VIVO_IQOO[RandomUtil.nextInt(0, FAMILY_VIVO_IQOO.size)]
            6 -> FAMILY_OPPO_ONEPLUS[RandomUtil.nextInt(0, FAMILY_OPPO_ONEPLUS.size)]
            7 -> FAMILY_HONOR[RandomUtil.nextInt(0, FAMILY_HONOR.size)]
            8 -> FAMILY_HUAWEI[RandomUtil.nextInt(0, FAMILY_HUAWEI.size)]
            9 -> FAMILY_SAMSUNG[RandomUtil.nextInt(0, FAMILY_SAMSUNG.size)]
            else -> {
                // mode == 2 或其他: 🎲 近几年全系真实热门机型随机选取
                ALL_REAL_MODELS[RandomUtil.nextInt(0, ALL_REAL_MODELS.size)]
            }
        }
    }

    @JvmStatic
    fun getSafeAlipayVersion(fallback: String = "12.12.30.8000"): String {
        return try {
            val v = fansirsqi.xposed.sesame.hook.context.AppContext.getAlipayVersion()?.versionString?.takeIf { it.isNotEmpty() }
            if (!v.isNullOrEmpty()) return v
            val ctx = fansirsqi.xposed.sesame.hook.context.AppContext.getContext()
            if (ctx != null) {
                val pkgInfo = ctx.packageManager?.getPackageInfo("com.eg.android.AlipayGphone", 0)
                val verName = pkgInfo?.versionName
                if (!verName.isNullOrEmpty()) return verName
            }
            fallback
        } catch (_: Throwable) {
            fallback
        }
    }

    private fun generateProfileFromTemplate(tpl: DeviceTemplate): DeviceProfile {
        val alipayVer = getSafeAlipayVersion("12.12.26.8100")
        return DeviceProfile(
            brand = tpl.brand,
            model = tpl.model,
            brandModel = tpl.brandModel,
            release = tpl.defaultRelease,
            buildId = tpl.buildId,
            alipayVer = alipayVer,
            chromeVer = generateDynamicChromeVer(),
            ucVer = generateDynamicUcVer(),
            screenWs = tpl.defaultScreen,
            deviceId = generateRandomDeviceId(),
            marketingName = tpl.marketingName
        )
    }

    private fun generateDynamicProfile(mode: Int = 2): DeviceProfile {
        return generateProfileFromTemplate(generateDynamicTemplate(mode))
    }

    /**
     * 智能解析并提取自定义 User-Agent 字符串，构造完整适配的 DeviceProfile
     */
    fun parseCustomUa(rawUa: String, fallbackAlipayVer: String = "12.12.26.8100"): DeviceProfile {
        val ua = rawUa.trim()

        // 1. 提取 Android 版本
        val releaseRegex = Regex("""Android\s+([0-9\.]+)""", RegexOption.IGNORE_CASE)
        val release = releaseRegex.find(ua)?.groupValues?.get(1)?.trim() ?: "14"

        // 2. 提取 Build ID (Build/xxx)
        val buildRegex = Regex("""Build/([a-zA-Z0-9_\.\-]+)""", RegexOption.IGNORE_CASE)
        val buildId = buildRegex.find(ua)?.groupValues?.get(1)?.trim() ?: "AP3A.241005.015"

        // 3. 提取机型 Model
        val modelMatch = Regex("""Android\s+[0-9\.]+;\s*(?:[a-zA-Z_\-]+;\s*)?([a-zA-Z0-9_\-\s,/]+?)(?:\s+Build|[;\)])""", RegexOption.IGNORE_CASE).find(ua)
        var rawModel = modelMatch?.groupValues?.get(1)?.trim() ?: ""
        if (rawModel.isEmpty() || rawModel.equals("wv", ignoreCase = true) || rawModel.equals("Mobile", ignoreCase = true)) {
            val alt = Regex(""";\s*([a-zA-Z0-9_\-]+(?:/[a-zA-Z0-9_\-]+)?)\s*(?:Build|\))""", RegexOption.IGNORE_CASE).find(ua)
            rawModel = alt?.groupValues?.get(1)?.trim() ?: "2311DRK48C"
        }

        // 4. 提取支付宝版本
        val alipayVerMatch = Regex("""AlipayClient/([0-9\.]+)""", RegexOption.IGNORE_CASE).find(ua)
            ?: Regex("""AliApp\(AP/([0-9\.]+)""", RegexOption.IGNORE_CASE).find(ua)
        val alipayVer = alipayVerMatch?.groupValues?.get(1) ?: fallbackAlipayVer

        // 5. 提取 Chrome 版本
        val chromeVerMatch = Regex("""Chrome/([0-9\.]+)""", RegexOption.IGNORE_CASE).find(ua)
        val chromeVer = chromeVerMatch?.groupValues?.get(1) ?: CAPTURED_CHROME_VERSION

        // 6. 提取 UCBrowser 版本
        val ucVerMatch = Regex("""UCBrowser/([0-9\.]+)""", RegexOption.IGNORE_CASE).find(ua)
        val ucVer = ucVerMatch?.groupValues?.get(1) ?: CAPTURED_MYWEB_VERSION

        // 7. 提取屏幕分辨率 ws:412|0|915
        val wsMatch = Regex("""ws:([0-9\|]+)""", RegexOption.IGNORE_CASE).find(ua)
        val screenWs = wsMatch?.groupValues?.get(1) ?: "412|0|915"

        // 8. 推导 Brand 与 Model
        val brand: String
        val model: String
        val brandModel: String
        if (rawModel.contains("/")) {
            val parts = rawModel.split("/")
            brand = parts[0]
            model = parts.getOrNull(1)?.substringAfter(",") ?: rawModel
            brandModel = rawModel
        } else {
            model = rawModel
            brand = when {
                model.startsWith("23", true) || model.startsWith("24", true) || model.startsWith("25", true) -> {
                    if (model.contains("RK", true) || model.contains("RA", true)) "Redmi" else "Xiaomi"
                }
                model.startsWith("V2", true) -> "vivo"
                model.startsWith("PK", true) || model.startsWith("PJ", true) || model.startsWith("PH", true) -> "OPPO"
                model.startsWith("PTP", true) || model.startsWith("BVL", true) || model.startsWith("FCP", true) -> "HONOR"
                model.startsWith("HBN", true) || model.startsWith("ALN", true) || model.startsWith("HBP", true) -> "HUAWEI"
                model.startsWith("SM-", true) -> "samsung"
                else -> "Android"
            }
            brandModel = if (brand.equals("Android", ignoreCase = true)) model else "$brand/$brand,$model"
        }

        // 9. 在真实机型库中反查 marketingName（让 UI 显示 "Redmi K70 Pro" 而不是型号代码）
        val knownMarketingName = ALL_REAL_MODELS.firstOrNull {
            it.model.equals(model, ignoreCase = true) || it.brandModel.endsWith(model, ignoreCase = true)
        }?.marketingName

        val deviceId = generateRandomDeviceId()
        return DeviceProfile(
            brand = brand,
            model = model,
            brandModel = brandModel,
            release = release,
            buildId = buildId,
            alipayVer = alipayVer,
            chromeVer = chromeVer,
            ucVer = ucVer,
            screenWs = screenWs,
            deviceId = deviceId,
            customHttpUa = ua,
            marketingName = knownMarketingName ?: "自定义UA ($model)"
        )
    }

    fun getSystemProp(prop: String): String {
        return try {
            val clazz = Class.forName("android.os.SystemProperties")
            val getMethod = clazz.getMethod("get", String::class.java)
            getMethod.invoke(null, prop) as? String ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    fun getNativeMarketName(): String {
        val candidates = listOf(
            "ro.vivo.market.name", // vivo
            "ro.product.marketname", // xiaomi
            "ro.vendor.oplus.market.enname", // oneplus
            "ro.vendor.oplus.market.name", // realme
            "ro.oppo.market.name", // oppo
            "ro.product.odm.device",
            "ro.product.brand"
        )
        for (prop in candidates) {
            val v = getSystemProp(prop).trim()
            if (v.isNotBlank()) return v
        }
        val model = android.os.Build.MODEL.orEmpty()
        return ALL_REAL_MODELS.firstOrNull { it.model.equals(model, ignoreCase = true) }?.marketingName.orEmpty()
    }

    /**
     * 格式化机型展示名：品牌 + 营销名 + 型号代码（如 vivo y70s se  V2238A）
     */
    @JvmStatic
    fun formatBrandModelDisplay(brand: String, marketingName: String?, model: String): String {
        val b = brand.trim()
        val m = model.trim()
        val rawName = (marketingName?.trim()?.takeIf { it.isNotBlank() } ?: getNativeMarketName()).trim()
        val cleanName = if (rawName.startsWith("自定义UA (", true)) "" else rawName

        if (cleanName.isBlank()) {
            return if (m.startsWith(b, true)) m else "$b  $m"
        }

        val withBrand = if (cleanName.startsWith(b, true)) {
            cleanName
        } else {
            "$b $cleanName"
        }

        return if (withBrand.contains(m, true)) {
            withBrand
        } else {
            "$withBrand  $m"
        }
    }

    @JvmStatic
    fun getDeviceUaSummary(): String {
        val p = getActiveProfile()
        return formatBrandModelDisplay(p.brand, p.marketingName, p.model)
    }

    /**
     * 获取系统原生默认设备配置
     */
    private fun getDefaultNativeProfile(): DeviceProfile {
        val alipayVer = getSafeAlipayVersion("12.12.30.8000")
        val releaseVer = android.os.Build.VERSION.RELEASE.ifEmpty { "14" }
        val model = android.os.Build.MODEL.ifEmpty { "V2238A" }
        val brand = android.os.Build.BRAND.ifEmpty { "vivo" }
        val brandModel = if (model.startsWith(brand, ignoreCase = true)) "$brand/$model" else "$brand/$brand,$model"
        return DeviceProfile(
            brand = brand,
            model = model,
            brandModel = brandModel,
            release = releaseVer,
            buildId = android.os.Build.ID.ifEmpty { "UP1A.231005.007" },
            alipayVer = alipayVer,
            // 内核与容器版本固定为抓包实测值：这两个值由支付宝运行时决定，不随机型变化。
            // 旧实现写死 Chrome/130 + UC/17.4.2 属于虚构版本，与生成路径的模板不一致。
            chromeVer = CAPTURED_CHROME_VERSION,
            ucVer = CAPTURED_MYWEB_VERSION,
            screenWs = "412|0|915",
            // 勿硬编码固定 DeviceId：每次实例化随机生成即可（会话内由 sessionProfile 缓存保证一致）
            deviceId = generateRandomDeviceId(),
            // 营销名自动识别本机机型（如 vivo y70s se）
            marketingName = getNativeMarketName().takeIf { it.isNotBlank() }
        )
    }

    /**
     * 重置会话指纹缓存
     */
    fun resetSessionProfile() {
        sessionProfile = null
        sessionProfileUa = null
    }

    /**
     * UA 变更后立即生效：清空会话级指纹缓存，下次请求按新 UA 重建。
     * （原实现同时记录冷却时间戳并承诺 10 分钟冷却，但框架从未调用校验函数，
     *   属无效承诺，已移除；UA 是否会被风控取决于服务端，不在此处阻断用户操作）
     */
    @JvmStatic
    fun recordUaChanged() {
        resetSessionProfile()
    }

    // UA 变更历史去重缓存：记录上次已持久化的键与 UA 原文，避免每次读取配置都重复写盘
    @Volatile
    private var lastRecordedUaKey: String? = null
    @Volatile
    private var lastRecordedUaValue: String? = null
    private const val UA_HISTORY_MAX = 20 // 历史记录最大保留条数
    // UA 属设备级设置，历史记录全局共享（不按支付宝账号隔离），避免切换账号后找不到之前保存的 UA
    private const val UA_HISTORY_KEY = "Eleme_UA_History_Global"

    /**
     * 记录 UA 变更历史（按账号持久化到 DataStore，JSON 数组，最新在前，去重且上限 20 条）
     * 记录内容包括 UA 原文、记录时间与机型展示名（「营销名-型号代码」格式），供 Web 设置页查看与一键回填
     */
    @JvmStatic
    fun recordUaHistory(rawUa: String?) {
        runCatching {
            val ua = rawUa?.trim().orEmpty()
            val key = UA_HISTORY_KEY
            // 会话级去重：同一账号同一 UA 不重复记录
            if (lastRecordedUaKey == key && lastRecordedUaValue == ua) {
                return
            }
            val existing = DataStore.get(key, String::class.java).orEmpty().ifEmpty { "[]" }
            val arr = org.json.JSONArray(existing)
            // 磁盘级去重：最新一条与本次相同则跳过（覆盖跨进程重复保存的场景）
            if (arr.length() > 0 && arr.optJSONObject(0)?.optString("ua") == ua) {
                lastRecordedUaKey = key
                lastRecordedUaValue = ua
                return
            }
            // 机型展示名：品牌 + 营销名 + 型号代码（如 vivo y70s se  V2238A）
            val modelDisplay = if (ua.isEmpty()) {
                val p = getDefaultNativeProfile()
                formatBrandModelDisplay(p.brand, p.marketingName, p.model)
            } else {
                val p = parseCustomUa(ua)
                formatBrandModelDisplay(p.brand, p.marketingName, p.model)
            }
            val entry = JSONObject()
            entry.put("ua", ua)
            entry.put("time", System.currentTimeMillis())
            entry.put("model", modelDisplay)
            val newArr = org.json.JSONArray()
            newArr.put(entry)
            for (i in 0 until arr.length()) {
                val old = arr.optJSONObject(i) ?: continue
                if (old.optString("ua") == ua) continue
                newArr.put(old)
                if (newArr.length() >= UA_HISTORY_MAX) break
            }
            DataStore.put(key, newArr.toString())
            lastRecordedUaKey = key
            lastRecordedUaValue = ua
        }
    }

    /**
     * 获取 UA 变更历史（JSON 数组字符串，最新在前；元素含 ua/time/model 字段，供 Web 设置页展示与回填）
     */
    @JvmStatic
    fun getUaHistory(): String {
        return runCatching {
            val global = DataStore.get(UA_HISTORY_KEY, String::class.java).orEmpty()
            val legacy = DataStore.get(ElemeAuth.getUidKey("Eleme_UA_History"), String::class.java).orEmpty()
            // 兼容读取旧版本按账号存储的历史：新键为空时才回退旧键，保证切换账号后仍能找回之前保存的 UA
            global.ifEmpty { legacy }.ifEmpty { "[]" }
        }.getOrDefault("[]")
    }

    /**
     * 清空 UA 变更历史
     */
    @JvmStatic
    fun clearUaHistory() {
        runCatching {
            DataStore.put(UA_HISTORY_KEY, "[]")
            lastRecordedUaKey = null
            lastRecordedUaValue = null
        }
    }

    /**
     * 获取指定或当前生效 UA 的结构化解析信息（供 Web 或 Native UI 弹窗实时预览展示）
     */
    @JvmStatic
    fun getProfileJson(rawUa: String? = null): String {
        return runCatching {
            val profile = if (!rawUa.isNullOrBlank()) {
                parseCustomUa(rawUa)
            } else {
                getActiveProfile()
            }
            val obj = JSONObject().apply {
                val displayModel = formatBrandModelDisplay(profile.brand, profile.marketingName, profile.model)
                put("model", displayModel)
                put("brandModel", profile.brandModel)
                put("system", "Android ${profile.release} (Build/${profile.buildId})")
                put("kernel", "Chrome ${profile.chromeVer} / MYWeb ${profile.ucVer}")
                put("screen", profile.screenWs)
                put("alipayVer", profile.alipayVer)
                put("ua", profile.httpUa())
                put("isCustom", !rawUa.isNullOrBlank())
            }
            obj.toString()
        }.getOrElse {
            // 兜底返回本机真实信息
            val m = android.os.Build.MODEL.orEmpty()
            val brd = android.os.Build.BRAND.orEmpty()
            val disp = formatBrandModelDisplay(brd, null, m)
            val dynamicVer = getSafeAlipayVersion()
            "{\"model\":\"$disp\",\"brandModel\":\"$brd/$m\",\"system\":\"Android ${android.os.Build.VERSION.RELEASE}\",\"kernel\":\"Chrome $CAPTURED_CHROME_VERSION / MYWeb $CAPTURED_MYWEB_VERSION\",\"screen\":\"\",\"alipayVer\":\"$dynamicVer\",\"ua\":\"\",\"isCustom\":false}"
        }
    }

    /**
     * 解析任务领奖 / 抽奖响应中的奖品描述（模块内唯一实现，供幸运星、抽免单、秒杀共用）。
     *
     * 结构与取值路径对齐 幸运星.py lottery_prize：
     * - 列表键依次尝试 rlist / rewards / rewardList / prizeList，均无则把根节点当单项；
     * - 名称取 materialInfo / rightMaterialInfoDTO / prizeMaterialInfo / uppPrizeResult.materialInfo 的 title，
     *   回退 prizeName / name / title；
     * - 数量取 discountInfo.reductionYuan / reduction / amount，回退 prizeValue / equityValue / value；
     * - benefitType(或 prizeType) 为 VIRTUAL_INTEGRAL / STAR 时输出「+N 幸运星」，其余按 名称 +N 组合。
     *
     * 解析不出描述时返回空串，由调用方打印完整响应，绝不返回“奖励”这类虚构兜底文案。
     */
    @JvmStatic
    fun extractPrizeDesc(root: JSONObject?): String {
        if (root == null) return ""
        // 对齐 幸运星.py lottery_prize：items = data if isinstance(data, list) else [data]
        // 抽奖响应的 data 有时直接是奖品数组，此时不能再按对象字段取
        val directArr = root.optJSONArray("data")
        val data = root.optJSONObject("data") ?: root
        val arr = directArr
            ?: data.optJSONArray("rlist")
            ?: data.optJSONArray("rewards")
            ?: data.optJSONArray("rewardList")
            ?: data.optJSONArray("prizeList")
        val items = mutableListOf<JSONObject>()
        if (arr != null && arr.length() > 0) {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { items.add(it) }
            }
        } else {
            items.add(data)
        }
        val out = mutableListOf<String>()
        for (it in items) {
            val dis = it.optJSONObject("discountInfo")
            val info = it.optJSONObject("materialInfo")
                ?: it.optJSONObject("rightMaterialInfoDTO")
                ?: it.optJSONObject("prizeMaterialInfo")
                ?: it.optJSONObject("uppPrizeResult")?.optJSONObject("materialInfo")
            val uppDis = it.optJSONObject("uppPrizeResult")?.optJSONObject("discountInfo")
            val btype = dis?.optString("benefitType").orEmpty()
                .ifEmpty { uppDis?.optString("benefitType").orEmpty() }
                .ifEmpty { it.optString("prizeType") }
            val amount = if (btype == "VIRTUAL_INTEGRAL" || btype == "STAR") {
                // 幸运星/虚拟积分仅提取真实数值字段，严禁读取 reductionYuan 虚构“元”单位
                it.optString("prizeValue").orEmpty().ifEmpty { null }
                    ?: it.optString("equityValue").orEmpty().ifEmpty { null }
                    ?: it.optString("value").orEmpty().ifEmpty { null }
                    ?: it.optString("prizeAmount").orEmpty().ifEmpty { null }
                    ?: it.optString("amount").orEmpty().ifEmpty { null }
                    ?: it.optString("prizeNum").orEmpty().ifEmpty { null }
                    ?: dis?.optString("amount").orEmpty().ifEmpty { null }
                    ?: uppDis?.optString("amount").orEmpty().ifEmpty { null }
            } else {
                dis?.optString("reductionYuan").orEmpty().ifEmpty { null }
                    ?: dis?.optString("reduction").orEmpty().ifEmpty { null }
                    ?: dis?.optString("amount").orEmpty().ifEmpty { null }
                    ?: uppDis?.optString("reductionYuan").orEmpty().ifEmpty { null }
                    ?: uppDis?.optString("reduction").orEmpty().ifEmpty { null }
                    ?: uppDis?.optString("amount").orEmpty().ifEmpty { null }
                    ?: it.optString("prizeAmount").orEmpty().ifEmpty { null }
                    ?: it.optString("prizeValue").orEmpty().ifEmpty { null }
                    ?: it.optString("equityValue").orEmpty().ifEmpty { null }
                    ?: it.optString("value").orEmpty().ifEmpty { null }
                    ?: it.optString("amount").orEmpty().ifEmpty { null }
                    ?: it.optString("prizeNum").orEmpty().ifEmpty { null }
            }
            val unit = it.optString("prizeUnit").ifEmpty { it.optString("unit") }
            var name = info?.optString("title").orEmpty()
                .ifEmpty { it.optString("prizeName") }
                .ifEmpty { it.optString("name") }
                .ifEmpty { it.optString("title") }
                .ifEmpty { it.optString("couponName") }
            if (name.isEmpty()) {
                name = when (btype) {
                    "VIRTUAL_INTEGRAL", "STAR" -> "幸运星"
                    "COUPON" -> "优惠券"
                    "RED_PACKET" -> "红包"
                    "INTEGRAL_PROPERTY" -> "积分"
                    else -> btype
                }
            }
            if (amount.isNullOrEmpty() && name.isEmpty()) continue
            when {
                btype == "VIRTUAL_INTEGRAL" || btype == "STAR" -> {
                    if (!amount.isNullOrEmpty()) {
                        out.add("+$amount 幸运星")
                    } else {
                        out.add("幸运星")
                    }
                }
                !amount.isNullOrEmpty() && name.isNotEmpty() && !name.contains(amount) ->
                    out.add("$amount$unit$name")
                name.isNotEmpty() -> out.add(name)
                else -> out.add("$amount$unit")
            }
        }
        return out.joinToString("、")
    }

    /**
     * 获取机型库全部可选机型名称（JSON 数组字符串，供 Web 设置页下拉框使用）
     */
    @JvmStatic
    fun getDeviceModelList(): String {
        return runCatching {
            val arr = org.json.JSONArray()
            for (tpl in ALL_REAL_MODELS) {
                arr.put(tpl.marketingName)
            }
            arr.toString()
        }.getOrDefault("[]")
    }

    /**
     * 按指定机型生成一份新的真实 UA（仅返回字符串，不落库不生效；是否保存由用户在编辑弹窗点击保存决定）
     * @param marketingName 机型库中的机型名称；传空或未匹配到则从全部机型中随机选取
     */
    @JvmStatic
    @JvmOverloads
    fun generateUaByModel(marketingName: String? = null): String {
        return runCatching {
            val name = marketingName?.trim().orEmpty()
            val tpl = if (name.isEmpty()) {
                generateDynamicTemplate(2)
            } else {
                ALL_REAL_MODELS.firstOrNull { it.marketingName.equals(name, ignoreCase = true) }
                    ?: generateDynamicTemplate(2)
            }
            generateProfileFromTemplate(tpl).httpUa()
        }.getOrDefault("")
    }

    /** 当前 UA 来源标签：用于任务日志标注是内置模板还是用户自定义 */
    @JvmStatic
    fun getUaSourceLabel(): String =
        if (ElemeTask.getElemeCustomUa().value.orEmpty().trim().isEmpty()) "内置模板" else "自定义UA"

    /**
     * 小程序 WebView UA 的判定特征：只取抓包中区分度最高的三段内核标记。
     * MYWeb 是支付宝小程序容器、UWS 是 UC 内核服务、UCBS 是内核版本串，三者缺一即非该结构；
     * 不校验 NebulaSDK/AlipayDefined 等通用段，避免把浏览器 UA 误判为小程序。
     */
    private val UA_TAIL_MARKS = arrayOf("MYWeb/", "UWS/", "UCBS/")

    fun isMiniProgramUa(ua: String): Boolean = UA_TAIL_MARKS.all { ua.contains(it) }

    /**
     * 精简 UA 体检结论，供任务日志使用：只输出「来源 + 结构与缺失项」，不打印整条 UA。
     * 完整 UA 仍写 runtime 日志，便于排查但不污染运行日志。
     */
    @JvmStatic
    fun briefUa(): String {
        val profile = getActiveProfile()
        val ua = profile.httpUa()
        val missing = UA_TAIL_MARKS.filterNot { ua.contains(it) }.map { it.removeSuffix("/") }
        val structure = if (missing.isEmpty()) {
            "小程序WebView ✅"
        } else {
            "⚠ 非小程序WebView（缺 ${missing.joinToString("/")}）"
        }
        val issues = profile.consistencyIssues()
        val consistency = if (issues.isEmpty()) {
            ""
        } else {
            " · ⚠ 指纹 ${issues.size} 处不一致（${issues.first()}${if (issues.size > 1) " 等" else ""}）"
        }
        return "${getUaSourceLabel()} · $structure$consistency"
    }

    fun isDarkThemeMode(context: android.content.Context?): Boolean =
        ElemeDialogs.isDarkThemeMode(context)

    @JvmStatic
    @JvmOverloads
    fun showActiveProfileDialog(context: android.content.Context? = null) =
        ElemeDialogs.showActiveProfileDialog(context)

    @JvmStatic
    @JvmOverloads
    fun showAccountStatusDialog(context: android.content.Context? = null) =
        ElemeDialogs.showAccountStatusDialog(context)

    @JvmStatic
    @JvmOverloads
    fun showMallListDialog(context: android.content.Context? = null, fetchFirst: Boolean = false) =
        ElemeDialogs.showMallListDialog(context, fetchFirst)

    /**
     * 获取当前生效的设备指纹配置
     * 默认使用系统原版真实指纹；若用户设置了自定义 UA 则使用自定义 UA
     * 缓存键绑定自定义 UA 原文：Web 端保存新 UA 后无需重启即可立即生效
     */
    fun getActiveProfile(): DeviceProfile {
        val customUa = runCatching {
            ElemeTask.getElemeCustomUa().value.orEmpty().trim()
        }.getOrDefault("")

        // 记录实际生效 UA 的变更历史（内部含去重：仅在 UA 相对上次记录发生变化时写盘）
        recordUaHistory(customUa)

        sessionProfile?.let { if (sessionProfileUa == customUa) return it }

        val alipayVer = getSafeAlipayVersion("12.12.30.8000")
        val profile = if (customUa.isNotEmpty()) {
            parseCustomUa(customUa, alipayVer)
        } else {
            getDefaultNativeProfile()
        }

        sessionProfile = profile
        sessionProfileUa = customUa
        return profile
    }

    fun getCurrentHttpUa(): String = getActiveProfile().httpUa()

    private const val PRIME_API = "mtop.alsc.user.session.ele.check"
    private const val FALLBACK_PRIME_API = "mtop.common.gettimestamp"

    /** 内存缓存服务端下发的最新 _m_h5_tk / _m_h5_tk_enc（按当前账号隔离） */
    private val h5TokenLock = Any()
    @Volatile
    private var cachedH5Uid: String? = null
    @Volatile
    private var cachedH5Tk: String = ""
    @Volatile
    private var cachedH5TkEnc: String = ""

    private fun extractCookieValue(cookie: String, name: String): String {
        if (cookie.isEmpty()) return ""
        return cookie.split(";")
            .map { it.trim() }
            .firstOrNull { it.startsWith("$name=") }
            ?.substringAfter("=")
            ?.trim()
            .orEmpty()
    }

    private fun upsertCookie(cookie: String, name: String, value: String): String {
        if (value.isEmpty()) return cookie
        val parts = cookie.split(";").map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        val idx = parts.indexOfFirst { it.substringBefore("=").trim() == name }
        if (idx >= 0) {
            parts[idx] = "$name=$value"
        } else {
            parts.add("$name=$value")
        }
        return parts.joinToString("; ")
    }

    private fun mergeH5Cookies(cookie: String): String {
        val uid = runCatching { fansirsqi.xposed.sesame.util.maps.UserMap.currentUid }.getOrNull()
        var merged = cookie
        synchronized(h5TokenLock) {
            if (uid != cachedH5Uid) {
                cachedH5Uid = uid
                cachedH5Tk = ""
                cachedH5TkEnc = ""
            }
            val tkInCookie = extractCookieValue(merged, "_m_h5_tk")
            if (tkInCookie.isNotEmpty()) {
                if (cachedH5Tk.isEmpty()) cachedH5Tk = tkInCookie
            } else if (cachedH5Tk.isNotEmpty()) {
                merged = upsertCookie(merged, "_m_h5_tk", cachedH5Tk)
            }
            val encInCookie = extractCookieValue(merged, "_m_h5_tk_enc")
            if (encInCookie.isNotEmpty()) {
                if (cachedH5TkEnc.isEmpty()) cachedH5TkEnc = encInCookie
            } else if (cachedH5TkEnc.isNotEmpty()) {
                merged = upsertCookie(merged, "_m_h5_tk_enc", cachedH5TkEnc)
            }
        }
        return merged
    }

    private fun absorbH5Cookies(setCookies: List<String>, currentCookie: String): String {
        if (setCookies.isEmpty()) return currentCookie
        val uid = runCatching { fansirsqi.xposed.sesame.util.maps.UserMap.currentUid }.getOrNull()
        var updated = currentCookie
        synchronized(h5TokenLock) {
            if (uid != cachedH5Uid) {
                cachedH5Uid = uid
                cachedH5Tk = ""
                cachedH5TkEnc = ""
            }
            for (line in setCookies) {
                val pair = line.substringBefore(";").trim()
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val name = pair.substring(0, eq).trim()
                val value = pair.substring(eq + 1).trim()
                if (name == "_m_h5_tk" && value.isNotEmpty()) {
                    cachedH5Tk = value
                    updated = upsertCookie(updated, "_m_h5_tk", value)
                } else if (name == "_m_h5_tk_enc" && value.isNotEmpty()) {
                    cachedH5TkEnc = value
                    updated = upsertCookie(updated, "_m_h5_tk_enc", value)
                }
            }
        }
        return updated
    }

    /**
     * 申领用户级 _m_h5_tk（优先用业务接口 alsc.user.session.ele.check 握手，公共接口仅作兜底）。
     */
    private fun primeH5Token(cookie: String, profile: DeviceProfile, force: Boolean = false): String {
        var working = mergeH5Cookies(cookie)
        if (!force && extractCookieValue(working, "_m_h5_tk").contains("_")) {
            return working
        }
        val ttid = "2021005151656223@alipay_android_${profile.alipayVer}"
        val encodedTtid = URLEncoder.encode(ttid, "UTF-8")
        val headers = HashMap<String, String>().apply {
            put("x-tap", "ap")
            put("Accept", "application/json")
            put("Referer", "https://${ElemeAuth.APP_ID}.hybrid.alipay-eco.com/")
            ElemeAuth.getUmt().takeIf { it.isNotEmpty() }?.let { put("x-umt", it) }
            ElemeAuth.getUtdid().takeIf { it.isNotEmpty() }?.let { put("x-utdid", it) }
            put("x-ele-ua", ElemeAuth.getEleUa().ifEmpty { profile.eleUa(ElemeAuth.APP_ID) })
            put("User-Agent", profile.customHttpUa?.takeIf { it.isNotBlank() } ?: ElemeAuth.getCapturedHttpUa().ifEmpty { profile.httpUa() })
        }
        val apis = listOf(PRIME_API, PRIME_API, FALLBACK_PRIME_API)
        for (primeApi in apis) {
            val t = System.currentTimeMillis()
            val url = "https://waimai-guide.ele.me/h5/$primeApi/1.0/2.0/?jsv=$JSV&appKey=$APP_KEY&t=$t&sign=0&api=$primeApi&v=1.0&type=originaljson&dataType=json&ttid=$encodedTtid&accountSite=eleme&data=%7B%7D"
            val httpRes = ElemeHttpUtil.getWithCookies(url, working, headers)
            working = absorbH5Cookies(httpRes.setCookies, working)
            if (extractCookieValue(working, "_m_h5_tk").contains("_")) {
                return working
            }
            runCatching { Thread.sleep(300) }
        }
        return working
    }

    /**
     * 计算阿里 H5 MTOP 签名：md5(token + "&" + t + "&" + appKey + "&" + data)
     */
    fun calculateSign(timestamp: Long, dataJson: String, token: String = ""): String {
        val raw = "$token&$timestamp&$APP_KEY&$dataJson"
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * 执行饿了么 MTOP 请求并返回结构化结果（严格对齐真机抓包 URL、Header 与协议规范）
     */
    fun execute(
        api: String,
        dataJson: String,
        cookie: String,
        method: String = "GET",
        version: String = "1.0",
        extraHeaders: Map<String, String>? = null,
        bypassRiskBlock: Boolean = false
    ): MtopResult {
        // 风控分级：仅记录日志，不全局熔断（签到/打点/领奖/抽奖各自独立容错）
        lastError = null
        lastResponse = null

        val profile = getActiveProfile()
        val ttid = "2021005151656223@alipay_android_${profile.alipayVer}"

        // 严格遵循阿里 Aladdin 引擎规范，保证 instance 参数完整
        val enrichedDataJson = runCatching {
            val obj = JSONObject(dataJson)
            if (!obj.has("instance")) obj.put("instance", "INNER")
            if (obj.has("longitude") && obj.has("latitude") && !obj.has("locationInfos")) {
                val lng = obj.optString("longitude")
                val lat = obj.optString("latitude")
                if (lng.isNotEmpty() && lat.isNotEmpty()) {
                    obj.put("locationInfos", "[\"{\\\"lng\\\":\\\"$lng\\\",\\\"lat\\\":\\\"$lat\\\"}\"]")
                }
            }
            obj.toString()
        }.getOrDefault(dataJson)

        val encodedData = URLEncoder.encode(enrichedDataJson, "UTF-8")
        val encodedTtid = URLEncoder.encode(ttid, "UTF-8")
        val isPost = method.equals("POST", ignoreCase = true)

        var workingCookie = mergeH5Cookies(cookie)
        if (api != PRIME_API && api != FALLBACK_PRIME_API &&
            !extractCookieValue(workingCookie, "_m_h5_tk").contains("_")
        ) {
            workingCookie = primeH5Token(workingCookie, profile)
        }

        for (attempt in 0 until 3) {
            val timestamp = System.currentTimeMillis()
            val mH5Tk = extractCookieValue(workingCookie, "_m_h5_tk")
            val token = mH5Tk.substringBefore("_", "")
            val sign = calculateSign(timestamp, enrichedDataJson, token)

            val commonQuery = "jsv=$JSV&appKey=$APP_KEY&t=$timestamp&sign=$sign&api=$api&dataType=json&method=${if (isPost) "POST" else "GET"}&timeout=10000&v=$version&type=originaljson&ttid=$encodedTtid&accountSite=eleme&native=true&enableCookie=true&prefetchTimeout=10000&mpHost=waimai-guide.ele.me&_bx-m=0.0.15"
            val requestUrl = if (isPost) {
                "https://waimai-guide.ele.me/h5/$api/$version/2.0/?$commonQuery"
            } else {
                "https://waimai-guide.ele.me/h5/$api/$version/2.0/?$commonQuery&data=$encodedData"
            }

            val headers = HashMap<String, String>()
            headers["x-tap"] = "ap"
            headers["Accept"] = "application/json"
            headers["Referer"] = "https://${ElemeAuth.APP_ID}.hybrid.alipay-eco.com/"
            headers["x-secext-city"] = "98"
            headers["x-decode-ua"] = "false"
            val reqId = "${UUID.randomUUID().toString().replace("-", "").uppercase()}|$timestamp"
            headers["x-eleme-requestid"] = reqId
            ElemeAuth.getUmt().takeIf { it.isNotEmpty() }?.let { headers["x-umt"] = it }
            ElemeAuth.getUtdid().takeIf { it.isNotEmpty() }?.let { headers["x-utdid"] = it }
            headers["x-ele-ua"] = ElemeAuth.getEleUa().ifEmpty { profile.eleUa(ElemeAuth.APP_ID) }
            headers["User-Agent"] = profile.customHttpUa?.takeIf { it.isNotBlank() }
                ?: ElemeAuth.getCapturedHttpUa().ifEmpty { profile.httpUa() }
            if (extraHeaders != null) headers.putAll(extraHeaders)

            val httpRes = if (isPost) {
                headers["Content-Type"] = "application/x-www-form-urlencoded;charset=UTF-8"
                val postBody = "data=$encodedData"
                ElemeHttpUtil.postWithCookies(requestUrl, postBody, workingCookie, headers)
            } else {
                ElemeHttpUtil.getWithCookies(requestUrl, workingCookie, headers)
            }
            workingCookie = absorbH5Cookies(httpRes.setCookies, workingCookie)
            val resp = httpRes.body

            if (resp == null) {
                val err = "[$api] 网络请求失败，未收到响应内容 (URL: $requestUrl)"
                lastError = err
                Log.error("ElemeMtopUtil", err)
                Log.other("饿了么", "❌ $err")
                return MtopResult(isSuccess = false, isNotLogin = false, errorMsg = err)
            }
            lastResponse = resp

            val parsed = runCatching {
                val root = JSONObject(resp)
                val ret = root.optJSONArray("ret")?.optString(0).orEmpty()
                val dataObj = root.optJSONObject("data")

                // TOKEN_EMPTY / TOKEN_EXPIRED 时先握手刷新 _m_h5_tk 后重试，不视为登录失效
                val isTokenIssue = ret.contains("TOKEN_EMPTY") || ret.contains("TOKEN_EXPIRED") || ret.contains("TOKEN_EXOIRED")
                if (isTokenIssue && attempt < 2) {
                    val gotNewTk = httpRes.setCookies.any { it.trim().startsWith("_m_h5_tk=") }
                    if (!gotNewTk) {
                        workingCookie = primeH5Token(workingCookie, profile, force = true)
                    }
                    runCatching { Thread.sleep(300) }
                    return@runCatching null // 标记需要重试
                }

                val innerData = dataObj?.optJSONObject("data")
                var errorCode = dataObj?.optString("errorCode")?.takeIf { it.isNotEmpty() }
                    ?: innerData?.optString("errorCode")?.takeIf { it.isNotEmpty() }
                    ?: root.optString("errorCode", "")
                var errorMessage = dataObj?.optString("errorMessage")?.takeIf { it.isNotEmpty() }
                    ?: dataObj?.optString("errorMsg")?.takeIf { it.isNotEmpty() }
                    ?: innerData?.optString("errorMessage")?.takeIf { it.isNotEmpty() }
                    ?: innerData?.optString("errorMsg")?.takeIf { it.isNotEmpty() }
                    ?: root.optString("errorMsg", "")

                // 深度解析阿里百川风控与阶段发奖拦截: data.REWARD_UPP 节点
                val rewardUpp = dataObj?.optJSONObject("REWARD_UPP")
                if (rewardUpp != null) {
                    val keys = rewardUpp.keys()
                    val uppErrors = mutableListOf<String>()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = rewardUpp.optString(k)
                        uppErrors.add(if (v.isNotEmpty()) "$k: $v" else k)
                    }
                    if (uppErrors.isNotEmpty()) {
                        val uppDetail = uppErrors.joinToString("; ")
                        errorMessage = if (errorMessage.isNotEmpty()) "$errorMessage ($uppDetail)" else uppDetail
                        if (errorCode.isEmpty()) {
                            errorCode = "RISK_USER"
                        }
                    }
                }

                // 账号级风控识别（排除 HAS_SIGN_IN / ALREADY / REPEAT 等业务提示；命中仅记日志不全局熔断）
                val alreadyHandled = Regex("HAS_SIGN_IN|ALREADY|REPEAT|已经签到|已签到").containsMatchIn("$ret $errorCode $errorMessage")
                if (!alreadyHandled && Regex(
                        "FAIL_BIZ_USER_RISK|用户存在风险|USER_RISK",
                        RegexOption.IGNORE_CASE
                    ).containsMatchIn("$ret $errorCode $errorMessage")
                ) {
                    accountRiskFlagged = true
                    Log.other("饿了么", "[$api] ⚠️ 触发风控提示：$ret $errorCode（按风控分级继续尝试其余独立环节）")
                    Log.error("ElemeMtopUtil", "[$api] 风控命中，完整响应:\n$resp")
                }

                val isNotLogin = ret.contains("SESSION_EXPIRED") || ret.contains("NOT_LOGIN") ||
                        ret.contains("SID_INVALID") ||
                        errorCode == "000502" || errorMessage.contains("需要登录") || errorMessage.contains("未登录") ||
                        resp.contains("\"errorCode\":\"000502\"")

                if (isNotLogin) {
                    Log.error("ElemeMtopUtil", "[$api] 会话已失效(需要重新登录)! 完整响应:\n$resp")
                    Log.other("饿了么", "[$api] ⚠️ 会话已失效(需要重新登录)，自动清除本地凭据以便刷新")
                    ElemeAuth.invalidate()
                    val err = "会话失效: 需要登录"
                    lastError = err
                    return@runCatching MtopResult(isSuccess = false, isNotLogin = true, errorCode = errorCode.ifEmpty { "000502" }, errorMsg = err, data = dataObj, rawJson = root)
                }

                if (ret.startsWith("SUCCESS") && (errorCode.isEmpty() || errorCode == "SUCCESS" || errorCode == "0")) {
                    MtopResult(isSuccess = true, isNotLogin = false, data = dataObj ?: root, rawJson = root)
                } else {
                    val readableErr = when {
                        errorMessage.isNotEmpty() && ret.isNotEmpty() -> "$ret ($errorMessage)"
                        errorMessage.isNotEmpty() -> errorMessage
                        else -> ret
                    }
                    val err = "[$api] 响应失败: $readableErr\n完整响应:\n$resp"
                    lastError = err
                    // 聚合 ret/errorCode/errorMsg 三处，判定是否为可预期的业务状态
                    val allErr = "$ret $errorCode $errorMessage $readableErr"
                    val isExpectedBizStatus = listOf(
                        "FAIL_BIZ_CHANCE_DAY_NO_ENOUGH_REMAIN", "ACT_LOTTERY_NOT_WINNING",
                        "NO_COUPON_LEFT", "NO_COUPON", "抽完", "机会不足",
                        "REPEAT", "ALREADY", "CHANCE", "NOT_WINNING",
                        // 签到模式不匹配与接口下线：由 signIn 统一降级处理
                        "REWARD_MODE_NOT_SIGNIN_AND_RECEIVE", "API_NOT_FOUNDED", "NOT_FOUNDED",
                        // 阶段未达成：可重试的临时状态，不是错误
                        "STAGE_NOT_FINISH", "STAGE_COUNT_NOT_ENOUGH", "TASK_NOT_FINISH",
                        "RECEIVE_MISSION_REWARD_NOT_IN_TIME_STAGE",
                        "RECEIVE_MISSION_REWARD_TARGET_HAD_RECEIVE_ERROR", "已全部领奖",
                        // 风控拦截：业务层已单独记入名单并打印，此处不重复刷屏
                        "405::行为受限", "417::"
                    ).any { allErr.contains(it) }
                    // 预期业务状态（如抽奖未中/已签到等）交由业务层打印 Log.other，此处不打 runtime/error；真实错误才打 error 与 other
                    if (!isExpectedBizStatus) {
                        Log.error("ElemeMtopUtil", err)
                        Log.other("饿了么", "❌ [$api] 响应失败: $readableErr")
                    }
                    MtopResult(isSuccess = false, isNotLogin = false, errorCode = errorCode, errorMsg = readableErr, data = dataObj, rawJson = root)
                }
            }.onFailure {
                val err = "[$api] 解析 JSON 异常: ${it.message}\n原始响应:\n$resp"
                lastError = err
                Log.error("ElemeMtopUtil", err)
                Log.other("饿了么", "❌ [$api] 解析 JSON 异常: ${it.message}")
            }.getOrElse {
                return MtopResult(isSuccess = false, isNotLogin = false, errorMsg = lastError.orEmpty())
            }

            if (parsed != null) {
                return parsed
            }
        }
        return MtopResult(isSuccess = false, isNotLogin = false, errorMsg = lastError.orEmpty().ifEmpty { "TOKEN_EMPTY 重试失败" })
    }

    /**
     * 发送饿了么 MTOP 请求（兼容旧调用，直接返回 data 节点）
     */
    fun send(
        api: String,
        dataJson: String,
        cookie: String,
        method: String = "GET",
        version: String = "1.0",
        extraHeaders: Map<String, String>? = null,
        bypassRiskBlock: Boolean = false
    ): JSONObject? {
        val result = execute(api, dataJson, cookie, method, version, extraHeaders, bypassRiskBlock)
        return if (result.isSuccess) result.data else null
    }
}
