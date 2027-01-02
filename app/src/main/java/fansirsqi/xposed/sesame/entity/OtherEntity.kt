package fansirsqi.xposed.sesame.entity

class OtherEntity(id: String, name: String) : MapperEntity() {
    init {
        this.id = id
        this.name = name
    }
}

object OtherEntityProvider {
    @JvmStatic
    fun listEcoLifeOptions(): List<OtherEntity> = listOf(
        OtherEntity("tick", "绿色行动🍃"),
        OtherEntity("plate", "光盘行动💽")
    )

    @JvmStatic
    fun listHealthcareOptions(): List<OtherEntity> = listOf(
        OtherEntity("FEEDS", "绿色医疗💉"),
        OtherEntity("BILL", "电子小票🎫")
    )

    @JvmStatic
    fun farmFamilyOption():List<OtherEntity> = listOf(
        OtherEntity("familySign", "每日签到📅"),
        OtherEntity("assignRights", "使用顶梁柱特权👷‍♂️"),
        OtherEntity("familyClaimReward", "领取奖励🏆️"),
        OtherEntity("feedFamilyAnimal", "帮喂小鸡🐔"),
        OtherEntity("eatTogetherConfig", "请吃美食🍲"),
        OtherEntity("deliverMsgSend", "道早安🌞"),
        OtherEntity("ExchangeFamilyDecoration", "兑换装饰物品🧱"),
        OtherEntity("shareToFriends", "好友分享🙆‍♂️|下方配置排除列表"),
    )

    @JvmStatic
    fun listPropGroupOptions(): List<OtherEntity> = listOf(
        OtherEntity(AntDodoPropGroupType.COLLECT_ANIMAL, "当前图鉴抽卡券 🎴"),
        OtherEntity(AntDodoPropGroupType.ADD_COLLECT_TO_FRIEND_LIMIT, "好友卡抽卡券 👥"),
        OtherEntity(AntDodoPropGroupType.UNIVERSAL_CARD, "万能卡 🃏")
    )

}
/**
 * 神奇物种道具组常量（下沉到 entity 层，供任务与实体选项共享）。
 */
object AntDodoPropGroupType {
    const val COLLECT_ANIMAL = "COLLECT_ANIMAL"
    const val ADD_COLLECT_TO_FRIEND_LIMIT = "ADD_COLLECT_TO_FRIEND_LIMIT"
    const val UNIVERSAL_CARD = "UNIVERSAL_CARD"
}
