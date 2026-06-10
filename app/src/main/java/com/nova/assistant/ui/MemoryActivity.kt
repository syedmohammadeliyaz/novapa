package com.nova.assistant.ui

import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.nova.assistant.R
import com.nova.assistant.data.MemoryStore
import com.nova.assistant.databinding.ActivityMemoryBinding

/** Lists every fact the assistant has learned; lets the user delete any of them. */
class MemoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMemoryBinding
    private lateinit var memory: MemoryStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMemoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        memory = MemoryStore(this).also { it.load() }

        binding.clearAllBtn.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear everything?")
                .setMessage("Forget all learned facts and the conversation summary?")
                .setPositiveButton("Clear") { _, _ -> memory.clear(); render() }
                .setNegativeButton("Cancel", null)
                .show()
        }
        render()
    }

    private fun render() {
        val container = binding.memoryContainer
        container.removeAllViews()
        val facts = memory.facts()
        binding.memoryEmpty.visibility = if (facts.isEmpty()) View.VISIBLE else View.GONE
        binding.clearAllBtn.visibility = if (facts.isEmpty()) View.GONE else View.VISIBLE
        for (fact in facts) {
            val row = layoutInflater.inflate(R.layout.row_memory, container, false)
            row.findViewById<TextView>(R.id.factText).text = fact
            row.findViewById<ImageButton>(R.id.factDelete).setOnClickListener {
                memory.removeFact(fact); render()
            }
            container.addView(row)
        }
    }
}
