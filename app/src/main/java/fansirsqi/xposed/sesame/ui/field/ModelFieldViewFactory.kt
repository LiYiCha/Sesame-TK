package fansirsqi.xposed.sesame.ui.field

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import fansirsqi.xposed.sesame.R
import fansirsqi.xposed.sesame.model.ModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.ChoiceModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.IntegerModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.ListModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.SelectAndCountModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.SelectAndCountOneModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.SelectModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.SelectOneModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.StringModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.TextModelField
import fansirsqi.xposed.sesame.ui.ChoiceDialog
import fansirsqi.xposed.sesame.ui.StringDialog
import fansirsqi.xposed.sesame.ui.logviewer.HtmlViewerActivity
import fansirsqi.xposed.sesame.ui.widget.ListDialog
import org.json.JSONException

/**
 * ModelField 的统一视图构建工厂，将弹窗/Activity 跳转集中留在 ui 层，
 * 使 model/modelFieldExt 保持为纯配置数据模型。
 */
object ModelFieldViewFactory {

    @JvmStatic
    fun createView(context: Context, field: ModelField<*>): View = when (field) {
        is ChoiceModelField -> buildListButton(context, field.name) { v ->
            ChoiceDialog.show(v.context, (v as Button).text, field)
        }
        is IntegerModelField -> buildListButton(context, field.name) { v ->
            StringDialog.showEditDialog(v.context, (v as Button).text, field)
        }
        is ListModelField -> buildListButton(context, field.name) { v ->
            StringDialog.showEditDialog(v.context, (v as Button).text, field)
        }
        is StringModelField -> buildListButton(context, field.name) { v ->
            StringDialog.showEditDialog(v.context, (v as Button).text, field)
        }
        is TextModelField.UrlTextModelField -> buildListButton(context, field.name) { v ->
            val innerContext = v.context
            val it = Intent(innerContext, HtmlViewerActivity::class.java)
            it.data = Uri.parse(field.configValue)
            innerContext.startActivity(it)
        }
        is TextModelField -> buildListButton(context, field.name) { v ->
            StringDialog.showReadDialog(v.context, (v as Button).text, field)
        }
        is SelectAndCountModelField -> buildListButton(context, field.name) { v ->
            ListDialog.show(v.context, (v as Button).text, field)
        }
        is SelectAndCountOneModelField -> buildListButton(context, field.name, maxHeight = null) { v ->
            ListDialog.show(v.context, (v as Button).text, field, ListDialog.ListType.RADIO)
        }
        is SelectModelField -> buildListButton(context, field.name) { v ->
            try {
                ListDialog.show(v.context, (v as Button).text, field)
            } catch (e: JSONException) {
                throw RuntimeException(e)
            }
        }
        is SelectOneModelField -> buildListButton(context, field.name, maxHeight = null) { v ->
            ListDialog.show(v.context, (v as Button).text, field, ListDialog.ListType.RADIO)
        }
        else -> field.getView(context)
    }

    private fun buildListButton(
        context: Context,
        label: CharSequence?,
        maxHeight: Int? = 180,
        onClick: (View) -> Unit
    ): Button = Button(context).apply {
        text = label
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        setTextColor(ContextCompat.getColor(context, R.color.selection_color))
        background = ContextCompat.getDrawable(context, R.drawable.dialog_list_button)
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        minHeight = 150
        if (maxHeight != null) this.maxHeight = maxHeight
        setPaddingRelative(40, 0, 40, 0)
        isAllCaps = false
        setOnClickListener(onClick)
    }
}
