package com.tetherolide.app;

import com.tetherolide.domain.ModelDescriptor;
import java.util.Comparator;

/** One scored routing candidate; lower scores rank better. */
final class RankedCandidate {

    ModelDescriptor model;
    int modality;
    int tools;
    int context;
    int health;
    int local;
    int preference;
    double cost;

    /** Orders by the documented routing criteria, cheapest only as a last tie-break. */
    static final class Order implements Comparator<RankedCandidate> {

        public int compare(RankedCandidate left, RankedCandidate right) {
            int result = Integer.compare(left.modality, right.modality);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(left.tools, right.tools);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(left.context, right.context);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(left.health, right.health);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(left.local, right.local);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(left.preference, right.preference);
            if (result != 0) {
                return result;
            }
            return Double.compare(left.cost, right.cost);
        }
    }
}
