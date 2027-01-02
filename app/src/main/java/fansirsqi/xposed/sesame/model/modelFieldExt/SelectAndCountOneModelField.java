package fansirsqi.xposed.sesame.model.modelFieldExt;
import fansirsqi.xposed.sesame.entity.KVMap;
import fansirsqi.xposed.sesame.model.ModelField;
import fansirsqi.xposed.sesame.entity.MapperEntity;
import fansirsqi.xposed.sesame.model.SelectModelFieldFunc;
import java.util.List;
import java.util.Objects;
public class SelectAndCountOneModelField extends ModelField<KVMap<String, Integer>> implements SelectModelFieldFunc {
    private SelectListFunc selectListFunc;
    private List<? extends MapperEntity> expandValue;
    public SelectAndCountOneModelField(String code, String name, KVMap<String, Integer> value, List<? extends MapperEntity> expandValue) {
        super(code, name, value);
        this.expandValue = expandValue;
    }
    public SelectAndCountOneModelField(String code, String name, KVMap<String, Integer> value, SelectListFunc selectListFunc) {
        super(code, name, value);
        this.selectListFunc = selectListFunc;
    }
    @Override
    public String getType() {
        return "SELECT_AND_COUNT_ONE";
    }
    public List<? extends MapperEntity> getExpandValue() {
        return selectListFunc == null ? expandValue : selectListFunc.getList();
    }
    @Override
    public void clear() {
        value = defaultValue;
    }
    @Override
    public Integer get(String id) {
        KVMap<String, Integer> KVMap = getValue();
        if (KVMap != null && Objects.equals(KVMap.getKey(), id)) {
            return KVMap.getValue();
        }
        return 0;
    }
    @Override
    public void add(String id, Integer count) {
        value = new KVMap<>(id, count);
    }
    @Override
    public void remove(String id) {
        KVMap<String, Integer> KVMap = getValue();
        if (KVMap != null && Objects.equals(KVMap.getKey(), id)) {
            value = defaultValue;
        }
    }
    @Override
    public Boolean contains(String id) {
        KVMap<String, Integer> KVMap = getValue();
        return KVMap != null && Objects.equals(KVMap.getKey(), id);
    }
    public interface SelectListFunc {
        List<? extends MapperEntity> getList();
    }
}