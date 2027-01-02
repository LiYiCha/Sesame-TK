package fansirsqi.xposed.sesame.model.modelFieldExt;
import fansirsqi.xposed.sesame.model.ModelField;
import fansirsqi.xposed.sesame.entity.MapperEntity;
import fansirsqi.xposed.sesame.model.SelectModelFieldFunc;
import java.util.List;
import java.util.Objects;
public class SelectOneModelField extends ModelField<String> implements SelectModelFieldFunc {
    private SelectListFunc selectListFunc;
    private List<? extends MapperEntity> expandValue;
    public SelectOneModelField(String code, String name, String value, List<? extends MapperEntity> expandValue) {
        super(code, name, value);
        this.expandValue = expandValue;
    }
    public SelectOneModelField(String code, String name, String value, SelectListFunc selectListFunc) {
        super(code, name, value);
        this.selectListFunc = selectListFunc;
    }
    @Override
    public String getType() {
        return "SELECT_ONE";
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
        return 0;
    }
    @Override
    public void add(String id, Integer count) {
        value = id;
    }
    @Override
    public void remove(String id) {
        if (Objects.equals(value, id)) {
            value = defaultValue;
        }
    }
    @Override
    public Boolean contains(String id) {
        return Objects.equals(value, id);
    }
    public interface SelectListFunc {
        List<? extends MapperEntity> getList();
    }
}