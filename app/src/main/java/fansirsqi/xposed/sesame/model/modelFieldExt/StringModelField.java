package fansirsqi.xposed.sesame.model.modelFieldExt;
import fansirsqi.xposed.sesame.model.ModelField;
public class StringModelField extends ModelField<String> {
    public StringModelField(String code, String name, String value) {
        super(code, name, value);
    }

    public StringModelField(String code, String name, String value, String desc) {
        super(code, name, value, desc);
    }
    @Override
    public String getType() {
        return "STRING";
    }
    @Override
    public String getConfigValue() {
        return value;
    }
    @Override
    public void setConfigValue(String configValue) {
        value = configValue;
    }
}
