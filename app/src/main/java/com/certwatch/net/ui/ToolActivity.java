
private void addBlacklistEntry(
        DnsblChecker.Entry entry,
        StatusColor status
) {
    addBlacklistMessage(getStatusLabel(status), status);
}

private void addBlacklistMessage(
        String message,
        StatusColor status
) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(android.view.Gravity.CENTER_VERTICAL);

    LinearLayout.LayoutParams rowParams =
            new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );

    rowParams.bottomMargin = Ui.dp(this, 12);
    row.setLayoutParams(rowParams);

    BulbView bulb = new BulbView(this, status);

    LinearLayout.LayoutParams bulbParams =
            new LinearLayout.LayoutParams(
                    Ui.dp(this, 42),
                    Ui.dp(this, 50)
            );

    bulbParams.rightMargin = Ui.dp(this, 10);
    row.addView(bulb, bulbParams);

    TextView label = new TextView(this);
    label.setText(message);
    label.setTextColor(0xFFFFFFFF);
    label.setTextSize(17);
    label.setTypeface(
            null,
            android.graphics.Typeface.BOLD
    );
    label.setGravity(android.view.Gravity.CENTER);
    label.setPadding(
            Ui.dp(this, 8),
            Ui.dp(this, 15),
            Ui.dp(this, 8),
            Ui.dp(this, 15)
    );

    GradientDrawable background = new GradientDrawable();
    background.setColor(getPastelColor(status));
    background.setCornerRadius(Ui.dp(this, 9));
    background.setStroke(
            Ui.dp(this, 2),
            0xFF000000
    );

    label.setBackground(background);

    row.addView(
            label,
            new LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1
            )
    );

    blacklistResults.addView(row);
}

private String getStatusLabel(StatusColor status) {
    if (status == StatusColor.RED) {
        return "EN LISTA NEGRA";
    }

    if (status == StatusColor.GREEN) {
        return "NO EN LISTA NEGRA";
    }

    return "NO CONCLUYENTE";
}

private int getPastelColor(StatusColor status) {
    if (status == StatusColor.RED) {
        return 0xFFE9AAAA;
    }

    if (status == StatusColor.GREEN) {
        return 0xFFA9D6B0;
    }

    return 0xFFF0D99B;
}
