package com.quantrity.anttester;

import android.content.Context;
import android.os.Build;
import android.text.Layout;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Keeps labels, values, and their actions together when text needs its own lines. */
public final class StatusRow extends LinearLayout {
    private TextView label;
    private TextView value;
    private LinearLayout actions;
    private int valueLeftPadding;
    private int valueRightPadding;

    public StatusRow(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        label = (TextView) getChildAt(0);
        value = (TextView) getChildAt(1);
        actions = (LinearLayout) getChildAt(2);
        valueLeftPadding = value.getPaddingLeft();
        valueRightPadding = value.getPaddingRight();
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int available = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight();
        int actionsWidth = visibleActionsWidth();
        boolean constrained = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED;
        boolean stack = constrained && Math.ceil(desiredWidth(label))
                + Math.ceil(Layout.getDesiredWidth(value.getText(), value.getPaint()))
                + valueLeftPadding + valueRightPadding + actionsWidth > available;

        if (actions != null) {
            actions.setOrientation(constrained && actionsWidth > available ? VERTICAL : HORIZONTAL);
        }
        int orientation = stack ? VERTICAL : HORIZONTAL;
        if (getOrientation() != orientation) setOrientation(orientation);
        LayoutParams params = (LayoutParams) value.getLayoutParams();
        params.width = stack ? LayoutParams.MATCH_PARENT : 0;
        params.weight = stack ? 0 : 1;
        value.setGravity(Build.VERSION.SDK_INT >= 17
                ? (stack ? Gravity.START : Gravity.END)
                : (stack ? Gravity.LEFT : Gravity.RIGHT));
        value.setPadding(stack ? 0 : valueLeftPadding, value.getPaddingTop(),
                stack ? 0 : valueRightPadding, value.getPaddingBottom());

        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private int visibleActionsWidth() {
        if (actions == null) return 0;
        int width = 0;
        for (int index = 0; index < actions.getChildCount(); index++) {
            View action = actions.getChildAt(index);
            // The action style gives each button a fixed touch target.
            if (action.getVisibility() != GONE) width += action.getLayoutParams().width;
        }
        return width;
    }

    private static float desiredWidth(TextView view) {
        return Layout.getDesiredWidth(view.getText(), view.getPaint())
                + view.getPaddingLeft() + view.getPaddingRight();
    }
}
