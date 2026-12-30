package fansirsqi.xposed.sesame.task.jingTanBlessing;

import fansirsqi.xposed.sesame.model.ModelFields;
import fansirsqi.xposed.sesame.model.ModelGroup;
import fansirsqi.xposed.sesame.task.ModelTask;
import fansirsqi.xposed.sesame.task.TaskCommon;
import fansirsqi.xposed.sesame.util.Log;

/**
 * 鲸探祈福独立任务模块（含签到、祈福任务、放生池喂鱼与拜访好友清扫）
 */
public class JingTanBlessingTask extends ModelTask {

    private static final String TAG = "JingTanBlessingTask";
    private final JingTanBlessing delegate = new JingTanBlessing();

    @Override
    public String getName() {
        return "鲸探祈福";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.OTHER;
    }

    @Override
    public String getIcon() {
        return "AntMember.png";
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        delegate.addSubFields(modelFields);
        return modelFields;
    }

    @Override
    public boolean check() {
        return !TaskCommon.IS_ENERGY_TIME;
    }

    @Override
    protected void runJava() {
        try {
            Log.debug(TAG, "执行开始-" + getName());
            delegate.runDirect();
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "鲸探祈福执行异常:", t);
        } finally {
            Log.debug(TAG, "执行结束-" + getName());
        }
    }
}
