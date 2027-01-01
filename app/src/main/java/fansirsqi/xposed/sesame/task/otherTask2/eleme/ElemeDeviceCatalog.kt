package fansirsqi.xposed.sesame.task.otherTask2.eleme

import fansirsqi.xposed.sesame.util.RandomUtil

/**
 * 饿了么 H5/小程序设备指纹机型库与 User-Agent 解析辅助工具。
 */
internal object ElemeDeviceCatalog {
    /** 抓包实测：支付宝小程序 WebView 内核版本 */
    const val CAPTURED_CHROME_VERSION = "126.0.6478.122"
    /** 抓包实测：支付宝小程序 MYWeb 容器版本 */
    const val CAPTURED_MYWEB_VERSION = "1.11.126.260911211123"

    data class DeviceTemplate(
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
    val ALL_REAL_MODELS: List<DeviceTemplate> =
        FAMILY_REDMI_K + FAMILY_XIAOMI_NUM + FAMILY_VIVO_IQOO + FAMILY_OPPO_ONEPLUS + FAMILY_HONOR + FAMILY_HUAWEI + FAMILY_SAMSUNG

    /**
     * WebView 内核版本：支付宝内置 UCCore 决定，同一支付宝版本下与设备无关，
     * 因此固定为 tb.log 抓包实测值 126.0.6478.122，而不是随机生成——
     * 随机版本号会随每次会话变化，本身就是明显的机器特征。
     */
    fun generateDynamicChromeVer(): String = CAPTURED_CHROME_VERSION

    /**
     * MYWeb 容器版本：同样由支付宝小程序运行时决定，固定为 tb.log 实测值。
     * 注意这不是 UC 浏览器版本（旧实现误填 17.x），UA 中该段形态为 MYWeb/1.11.126.260911211123。
     */
    fun generateDynamicUcVer(): String = CAPTURED_MYWEB_VERSION

    fun generateRandomDeviceId(): String {
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789+/"
        return (1..24).map { chars[RandomUtil.nextInt(0, chars.length)] }.joinToString("")
    }

    fun generateDynamicTemplate(mode: Int): DeviceTemplate {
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


    /**
     * 智能解析并提取自定义 User-Agent 字符串，构造完整适配的 DeviceProfile
     */
    fun parseCustomUa(rawUa: String, fallbackAlipayVer: String = "12.12.26.8100"): ElemeMtopUtil.DeviceProfile {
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
        return ElemeMtopUtil.DeviceProfile(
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

}
