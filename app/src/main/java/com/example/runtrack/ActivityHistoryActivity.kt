package com.example.runtrack

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.dashboard.ActivityItem
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ActivityHistoryActivity : BaseActivity() {

    private lateinit var btnBack: ImageView
    private lateinit var etSearch: EditText
    private lateinit var btnClearSearch: ImageView
    private lateinit var chipGroupFilters: ChipGroup
    private lateinit var rvHistory: RecyclerView
    private lateinit var progressHistory: ProgressBar
    private lateinit var layoutEmpty: View
    private lateinit var btnResetFilters: MaterialButton

    private lateinit var adapter: ActivityHistoryAdapter
    private var searchJob: Job? = null
    private var currentQuery: String = ""
    private var currentTypeFilter: String = "Tất cả"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_history)

        val root = findViewById<View>(R.id.root_activity_history)
        root?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { _, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                it.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }

        initViews()
        setupRecyclerView()
        setupListeners()
        loadActivities()
    }

    override fun onResume() {
        super.onResume()
        adapter.notifyDataSetChanged()
    }

    private fun initViews() {
        btnBack = findViewById(R.id.btn_back_history)
        etSearch = findViewById(R.id.et_search_history)
        btnClearSearch = findViewById(R.id.btn_clear_search)
        chipGroupFilters = findViewById(R.id.chip_group_filters)
        rvHistory = findViewById(R.id.rv_activity_history)
        progressHistory = findViewById(R.id.progress_history)
        layoutEmpty = findViewById(R.id.layout_history_empty)
        btnResetFilters = findViewById(R.id.btn_reset_filters)
    }

    private fun setupRecyclerView() {
        adapter = ActivityHistoryAdapter(arrayListOf()) { item ->
            openActivityDetail(item)
        }
        rvHistory.layoutManager = LinearLayoutManager(this)
        rvHistory.adapter = adapter
    }

    private fun setupListeners() {
        btnBack.setOnClickListener { finish() }

        btnClearSearch.setOnClickListener {
            etSearch.setText("")
        }

        btnResetFilters.setOnClickListener {
            etSearch.setText("")
            chipGroupFilters.check(R.id.chip_filter_all)
            currentQuery = ""
            currentTypeFilter = "Tất cả"
            loadActivities()
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim() ?: ""
                btnClearSearch.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
                
                searchJob?.cancel()
                searchJob = lifecycleScope.launch(Dispatchers.Main) {
                    delay(300)
                    if (query != currentQuery) {
                        currentQuery = query
                        loadActivities()
                    }
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        chipGroupFilters.setOnCheckedStateChangeListener { group, checkedIds ->
            if (checkedIds.isNotEmpty()) {
                val chip = group.findViewById<Chip>(checkedIds[0])
                currentTypeFilter = chip?.text?.toString() ?: "Tất cả"
            } else {
                currentTypeFilter = "Tất cả"
            }
            loadActivities()
        }
    }

    private fun loadActivities() {
        progressHistory.visibility = View.VISIBLE
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val filterParam = if (currentTypeFilter == "Tất cả") null else currentTypeFilter
                val res = ApiClient.getAuthenticatedService(this@ActivityHistoryActivity).getActivities(
                    q = currentQuery.ifBlank { null },
                    activityType = filterParam,
                    page = 1,
                    limit = 100
                )

                runOnUiThread {
                    progressHistory.visibility = View.GONE
                    if (res.isSuccessful && res.body() != null) {
                        val list = res.body()!!
                        adapter.updateList(list)
                        if (list.isEmpty()) {
                            rvHistory.visibility = View.GONE
                            layoutEmpty.visibility = View.VISIBLE
                        } else {
                            rvHistory.visibility = View.VISIBLE
                            layoutEmpty.visibility = View.GONE
                        }
                    } else {
                        Toast.makeText(
                            this@ActivityHistoryActivity,
                            "Lỗi tải danh sách hoạt động (${res.code()})",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progressHistory.visibility = View.GONE
                    Toast.makeText(
                        this@ActivityHistoryActivity,
                        "Lỗi kết nối server: ${e.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun openActivityDetail(item: ActivityItem) {
        val intent = Intent(this, RunSummaryActivity::class.java).apply {
            putExtra(RunSummaryActivity.EXTRA_ACTIVITY_JSON, com.google.gson.Gson().toJson(item))
            putExtra(RunSummaryActivity.EXTRA_DISTANCE_KM, item.distance_km.toDouble())
            val durationSec = if (item.duration_seconds > 0) item.duration_seconds else item.duration_minutes * 60
            putExtra(RunSummaryActivity.EXTRA_DURATION_SECONDS, durationSec)
            putExtra(RunSummaryActivity.EXTRA_ACTIVITY_SAVED, true)
        }
        startActivity(intent)
    }
}
