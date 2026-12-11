package io.smileinspector.cms.auth.permission

object Permission {
    const val ROOT_ADMIN = "root_admin"
    const val ACCOUNT_ADMIN = "account_admin"
    const val CASES_READ = "cms_cases_read"
    const val CASES_WRITE = "cms_cases_write"
    const val UNLOCK_CASE = "cms_cases_unlock"
    const val WORKFLOW_EXPORT = "workflow_export"
    const val ALLOW_AI_ARTICULATION = "allow_ai_articulation"
    const val ALLOW_AI_SEGMENTATION = "allow_ai_segmentation"
    const val ALLOW_AI_CBCT_SEGMENTATION = "allow_ai_cbct_segmentation"
    const val ALLOW_AI_FINAL_POSITION = "allow_ai_final_position"
    const val ALLOW_MODEL_PREPARATION = "allow_model_preparation"
    const val VIEW_ALL_ACCOUNT_CASES = "view_all_account_cases"
}
