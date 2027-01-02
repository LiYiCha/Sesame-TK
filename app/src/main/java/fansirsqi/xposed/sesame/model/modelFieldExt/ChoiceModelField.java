package fansirsqi.xposed.sesame.model.modelFieldExt;



import fansirsqi.xposed.sesame.model.ModelField;
public class ChoiceModelField extends ModelField<Integer> {
    private String[] choiceArray;

    public ChoiceModelField(String code, String name, Integer value) {
        super(code, name, value);
    }
    public ChoiceModelField(String code, String name, Integer value, String[] choiceArray) {
        super(code, name, value);
        this.choiceArray = choiceArray;
    }

    public ChoiceModelField(String code, String name, Integer value,String desc) {
        super(code, name, value, desc);
    }
    public ChoiceModelField(String code, String name, Integer value, String[] choiceArray,String desc) {
        super(code, name, value, desc);
        this.choiceArray = choiceArray;
    }

    @Override
    public String getType() {
        return "CHOICE";
    }
    public String[] getExpandKey() {
        return choiceArray;
    }
}
