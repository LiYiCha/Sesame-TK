package fansirsqi.xposed.sesame.task.jingTanBlessing;

import org.json.JSONArray;
import org.json.JSONObject;

import de.robv.android.xposed.XposedHelpers;
import fansirsqi.xposed.sesame.hook.ApplicationHook;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.maps.UserMap;

/**
 * 鲸探祈福新号选角与当前账号性别读取辅助类。
 */
final class JingTanUserProfileHelper {

    private static final String TAG = "JingTanBlessing";

    private JingTanUserProfileHelper() {
    }

    static void ensureNpcChosen() {
        try {
            String resp = JingTanBlessingRpcCall.queryCottageOutside();
            JSONObject jo = JingTanHelpers.parseObj(resp);
            if (!JingTanHelpers.isBizSuccess(jo)) {
                Log.debug("鲸探祈福🧭选角状态查询失败: " + JingTanHelpers.clipValue(resp));
                return;
            }
            JSONObject block = jo.optJSONObject("newUserBlock");
            if (block == null) {
                Log.debug("鲸探祈福🧭无新号引导信息，跳过选角检测");
                return;
            }
            if (block.optBoolean("hasChooseNpc", true)) {
                Log.debug("鲸探祈福🧭已选择守护兽");
                return;
            }
            JSONArray configs = block.optJSONArray("npcConfig");
            if (configs == null || configs.length() == 0) {
                Log.runtime("鲸探祈福🧭新号未选择守护兽，但服务端未返回可选守护兽(npcConfig为空)，跳过");
                return;
            }
            String gender = querySelfGender();
            int index = ("f".equals(gender) && configs.length() > 1) ? 1 : 0;
            JSONObject chosen = configs.optJSONObject(index);
            String npcType = chosen != null ? chosen.optString("npcType", "") : "";
            if (npcType.isEmpty()) {
                Log.runtime("鲸探祈福🧭新号未选择守护兽，服务端npcConfig第" + (index + 1) + "项缺少npcType，跳过");
                return;
            }
            String npcName = chosen.optString("npcName", npcType);
            String genderLabel = "f".equals(gender) ? "女" : ("m".equals(gender) ? "男" : "未知/未公开");
            Log.runtime("鲸探祈福🧭新号未选择守护兽，账号性别=" + genderLabel
                    + "，自动选择候选[" + npcName + "](" + npcType + ")");
            String r = JingTanBlessingRpcCall.chooseNpcActor(npcType);
            if (JingTanHelpers.isBizSuccess(r)) {
                Log.other("鲸探祈福🧭选择守护兽[" + npcName + "]成功");
            } else {
                Log.runtime("鲸探祈福🧭选择守护兽[" + npcName + "]失败: " + JingTanHelpers.clipValue(r));
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    /**
     * 读取当前支付宝登录账号登记的性别："m"=男、"f"=女、""=未知/未公开。
     */
    static String querySelfGender() {
        try {
            String g = JingTanHelpers.readGenderFromObject(ApplicationHook.getUserObject());
            if (!g.isEmpty()) {
                return g;
            }
        } catch (Throwable ignored) {
        }
        try {
            Object ui = getSelfAuthUserInfo();
            String g = JingTanHelpers.readGenderFromObject(ui);
            if (!g.isEmpty()) {
                return g;
            }
        } catch (Throwable ignored) {
        }
        try {
            String selfUid = UserMap.currentUid;
            if (selfUid != null && !selfUid.isEmpty()) {
                ClassLoader cl = ApplicationHook.getClassLoader();
                Object rpcService = ApplicationHook.getServiceObject(
                        "com.alipay.mobile.framework.service.common.RpcService");
                Class<?> socialClass = XposedHelpers.findClassIfExists(
                        "com.alipay.mobilerelation.rpc.ScocialInfoQueryRpc", cl);
                if (rpcService != null && socialClass != null) {
                    Object social = XposedHelpers.callMethod(rpcService, "getRpcProxy", socialClass);
                    Class<?> reqClass = XposedHelpers.findClass(
                            "com.alipay.mobilerelation.rpc.protobuf.profilemessage.Request", cl);
                    Object req = XposedHelpers.newInstance(reqClass);
                    XposedHelpers.setObjectField(req, "targetUserId", selfUid);
                    String loginId = JingTanHelpers.readStringField(getSelfAuthUserInfo(), "getLogonId");
                    if (!loginId.isEmpty()) {
                        XposedHelpers.setObjectField(req, "alipayAccount", loginId);
                    }
                    Object result = XposedHelpers.callMethod(social, "getProfileV2", req);
                    Object baseInfo = result == null ? null : XposedHelpers.getObjectField(result, "baseInfo");
                    if (baseInfo != null) {
                        String g = JingTanHelpers.readGenderFromObject(baseInfo);
                        if (!g.isEmpty()) {
                            return g;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static Object getSelfAuthUserInfo() {
        try {
            Object auth = ApplicationHook.getServiceObject(
                    "com.alipay.mobile.framework.service.ext.security.AuthService");
            return auth == null ? null : XposedHelpers.callMethod(auth, "getUserInfo");
        } catch (Throwable ignored) {
            return null;
        }
    }
}
