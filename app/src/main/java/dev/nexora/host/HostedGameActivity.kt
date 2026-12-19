private fun launchMinecraft() {
    try {
        val intent = Intent().apply {
            setClassName(
                packageName,
                "dev.nexora.host.HostedMinecraftActivity"
            )
        }

        startActivity(intent)

        subtitleView.text = "STARTING IN-PROCESS MINECRAFT"
        appendReport(
            "\n\nNEXORA HOST LAUNCH\n" +
            "TARGET: HostedMinecraftActivity\n" +
            "PROCESS: dev.nexora.host:game\n" +
            "MODE: IN-PROCESS HOST ATTEMPT\n" +
            "EXTERNAL MINECRAFT LAUNCH: DISABLED"
        )
    } catch (e: Exception) {
        appendReport(
            "\n\nNEXORA HOST START FAILED\n" +
            "${e.javaClass.simpleName}: ${e.message}"
        )

        Toast.makeText(
            this,
            "NEXORA host gagal: ${e.message}",
            Toast.LENGTH_LONG
        ).show()
    }
}
