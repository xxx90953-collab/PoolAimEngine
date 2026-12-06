package com.example.poolaimapp

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.graphics.BitmapFactory
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var imageView: ImageView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 24, 24, 24)
            setBackgroundColor(0xFF12181F.toInt())
        }

        val title = TextView(this).apply {
            text = "POOL AIM ENGINE"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
        }
        root.addView(title, LinearLayout.LayoutParams(-1, -2))

        val chooseButton = Button(this).apply {
            text = "اختيار صورة لطاولة البلياردو"
            setOnClickListener { chooseTableImage() }
        }
        root.addView(chooseButton, LinearLayout.LayoutParams(-1, -2))

        status = TextView(this).apply {
            text = "اختر صورة واضحة للطاولة لبدء تحليلها."
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(0xFFE0E0E0.toInt())
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2))

        imageView = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "صورة طاولة البلياردو المختارة"
        }
        root.addView(
            imageView,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        setContentView(root)
    }

    private fun chooseTableImage() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        startActivityForResult(
            Intent.createChooser(intent, "اختر صورة الطاولة"),
            REQUEST_IMAGE
        )
    }

    @Deprecated("Using the activity result callback for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_IMAGE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.openInputStream(uri).use { stream ->
                val bitmap = BitmapFactory.decodeStream(stream)
                if (bitmap == null) {
                    status.text = "تعذر قراءة الصورة. جرّب صورة أخرى."
                    return
                }
                imageView.setImageBitmap(bitmap)
                status.text = "تم تحميل الصورة بنجاح. الخطوة التالية: تحديد الطاولة والكرات."
            }
        } catch (_: Exception) {
            status.text = "تعذر فتح الصورة. اختر صورة أخرى."
        }
    }

    companion object {
        private const val REQUEST_IMAGE = 4102
    }
}
