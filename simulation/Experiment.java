import java.util.*;

public class Experiment {
    public static void main(String[] args) {
        System.out.println("arrival_gap,seed,policy,mean_wait,max_wait,priority_wait,normal_wait");
        for (int gap : new int[]{3,6,12}) {
            for (int seed=0;seed<10;seed++) {
                var rng=new Random(seed);
                var jobs=new ArrayList<QueueSimulation.Job>();
                long arrival=0;
                for(int i=0;i<1000;i++){
                    arrival+=rng.nextInt(gap);
                    jobs.add(new QueueSimulation.Job(i,arrival,1+rng.nextInt(5),rng.nextInt(4)==0));
                }
                for(var policy:QueueSimulation.Policy.values()){
                    var r=QueueSimulation.simulate(jobs,policy,2);
                    System.out.printf(Locale.ROOT,"%d,%d,%s,%.6f,%d,%.6f,%.6f%n",gap,seed,policy,r.meanWait(),r.maxWait(),r.priorityWait(),r.normalWait());
                }
            }
        }
    }
}
