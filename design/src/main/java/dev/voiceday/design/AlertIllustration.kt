package dev.voiceday.design

enum class AlertIllustration(val key: String, val drawable: Int) {
    Water("water", R.drawable.alert_water),
    Meals("meals", R.drawable.alert_meals),
    Shopping("shopping", R.drawable.alert_shopping),
    Errands("errands", R.drawable.alert_errands),
    Chores("chores", R.drawable.alert_chores),
    Break("break", R.drawable.alert_break),
    Walking("walking", R.drawable.alert_walking),
    Workout("workout", R.drawable.alert_workout),
    Gym("gym", R.drawable.alert_gym),
    GoingOut("going_out", R.drawable.alert_going_out),
    Meetup("meetup", R.drawable.alert_meetup),
    Date("date", R.drawable.alert_date),
    Meeting("meeting", R.drawable.alert_meeting),
    Appointment("appointment", R.drawable.alert_appointment),
    DoctorVisit("doctor_visit", R.drawable.alert_doctor_visit),
    Medicine("medicine", R.drawable.alert_medicine),
    Work("work", R.drawable.alert_work),
    Study("study", R.drawable.alert_study),
    General("general", R.drawable.alert_general);

    companion object {
        fun forKey(key: String?) = entries.firstOrNull { it.key == key } ?: General
    }
}
