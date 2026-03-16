package com.example.airplane2dgame

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val buttons = mapOf(
            R.id.btnEasy   to 0,
            R.id.btnNormal to 1,
            R.id.btnHard   to 2,
            R.id.btnInsane to 3
        )
        buttons.forEach { (id, level) ->
            findViewById<Button>(id).setOnClickListener {
                startActivity(
                    Intent(this, GameActivity::class.java)
                        .putExtra("difficulty", level)
                )
            }
        }
    }
}
