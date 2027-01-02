package fansirsqi.xposed.sesame.model.modelFieldExt;



import java.util.List;
import java.util.Map;

import fansirsqi.xposed.sesame.entity.MapperEntity;
import fansirsqi.xposed.sesame.model.ModelField;
import fansirsqi.xposed.sesame.model.SelectModelFieldFunc;
/**
 * 数据结构说明
 * Map<String, Integer> 表示已选择的数据与已经设置的数量映射关系
 * List<? extends IdAndName> 需要选择的数据
 */
public class SelectAndCountModelField extends ModelField<Map<String, Integer>> implements SelectModelFieldFunc {
    private SelectListFunc selectListFunc;
    private List<? extends MapperEntity> expandValue;
    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, List<? extends MapperEntity> expandValue) {
        super(code, name, value);
        this.expandValue = expandValue;
    }
    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, SelectListFunc selectListFunc) {
        super(code, name, value);
        this.selectListFunc = selectListFunc;
    }
    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, List<? extends MapperEntity> expandValue, String desc) {
        super(code, name, value, desc);
        this.expandValue = expandValue;
    }
    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, SelectListFunc selectListFunc, String desc) {
        super(code, name, value, desc);
        this.selectListFunc = selectListFunc;
    }
    @Override
    public String getType() {
        return "SELECT_AND_COUNT";
    }
    public List<? extends MapperEntity> getExpandValue() {
        return selectListFunc == null ? expandValue : selectListFunc.getList();
    }
    @Override
    public void clear() {
        getValue().clear();
    }
    @Override
    public Integer get(String id) {
        return getValue().get(id);
    }
    @Override
    public void add(String id, Integer count) {
        getValue().put(id, count);
    }
    @Override
    public void remove(String id) {
        getValue().remove(id);
    }
    @Override
    public Boolean contains(String id) {
        return getValue().containsKey(id);
    }

    public interface SelectListFunc {
        List<? extends MapperEntity> getList();
    }
}
