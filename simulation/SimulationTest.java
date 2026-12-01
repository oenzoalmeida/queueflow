import java.util.*;
public class SimulationTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){var jobs=List.of(new QueueSimulation.Job(1,0,4,false),new QueueSimulation.Job(2,0,1,true),new QueueSimulation.Job(3,0,2,false));var f=QueueSimulation.simulate(jobs,QueueSimulation.Policy.FIFO,2);check(f.meanWait()==3 && f.maxWait()==5 && f.priorityWait()==4);var s=QueueSimulation.simulate(jobs,QueueSimulation.Policy.STRICT,2);check(s.priorityWait()==0 && s.maxWait()==5);var w=QueueSimulation.simulate(jobs,QueueSimulation.Policy.WEIGHTED,2);check(w.priorityWait()==6 && w.maxWait()==6);check(QueueSimulation.simulate(List.of(),QueueSimulation.Policy.FIFO,1).count()==0);try{QueueSimulation.simulate(jobs,QueueSimulation.Policy.FIFO,0);throw new AssertionError();}catch(IllegalArgumentException expected){}System.out.println("5 scenarios passed");}
}
